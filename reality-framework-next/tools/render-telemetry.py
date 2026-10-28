"""Windows/NVIDIA sampler and timestamp-aligned report. Python standard library only."""
import argparse
import bisect
import csv
import ctypes as c
from ctypes import wintypes as w
import json
import math
import os
from pathlib import Path
import statistics as st
import time


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8-sig"))


def write_json(path, data):
    Path(path).write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")


class Nvml:
    """Read-only NVML: device-wide counters, no clock/power settings."""
    class Util(c.Structure):
        _fields_ = [("gpu", c.c_uint), ("memory", c.c_uint)]

    class Memory(c.Structure):
        _fields_ = [("total", c.c_ulonglong), ("free", c.c_ulonglong), ("used", c.c_ulonglong)]

    def __init__(self, dll):
        self.lib = c.CDLL(str(dll))
        if self.lib.nvmlInit_v2():
            raise RuntimeError("nvmlInit_v2 failed")
        self.device = c.c_void_p()
        if self.lib.nvmlDeviceGetHandleByIndex_v2(c.c_uint(0), c.byref(self.device)):
            self.lib.nvmlShutdown()
            raise RuntimeError("NVML device 0 unavailable")

    def uint(self, function, *args):
        value = c.c_uint()
        rc = getattr(self.lib, function)(self.device, *[c.c_uint(a) for a in args], c.byref(value))
        return value.value if rc == 0 else None

    def sample(self):
        util, mem = self.Util(), self.Memory()
        urc = self.lib.nvmlDeviceGetUtilizationRates(self.device, c.byref(util))
        mrc = self.lib.nvmlDeviceGetMemoryInfo(self.device, c.byref(mem))
        power = self.uint("nvmlDeviceGetPowerUsage")
        return dict(
            gpu_percent=util.gpu if not urc else None,
            gpu_memory_controller_percent=util.memory if not urc else None,
            gpu_graphics_mhz=self.uint("nvmlDeviceGetClockInfo", 0),
            gpu_sm_mhz=self.uint("nvmlDeviceGetClockInfo", 1),
            gpu_memory_mhz=self.uint("nvmlDeviceGetClockInfo", 2),
            gpu_used_mib=mem.used / 1048576 if not mrc else None,
            gpu_total_mib=mem.total / 1048576 if not mrc else None,
            gpu_watts=power / 1000 if power is not None else None,
            gpu_temp_c=self.uint("nvmlDeviceGetTemperature", 0),
        )

    def close(self):
        self.lib.nvmlShutdown()


class Windows:
    class Mem(c.Structure):
        _fields_ = [("length", w.DWORD), ("load", w.DWORD)] + [
            (k, c.c_ulonglong) for k in
            ("total", "available", "page_total", "page_available", "virtual_total", "virtual_available", "extended")
        ]

    class ProcessMem(c.Structure):
        _fields_ = [("cb", w.DWORD), ("faults", w.DWORD)] + [
            (k, c.c_size_t) for k in
            ("peak_working", "working", "peak_paged", "paged", "peak_nonpaged", "nonpaged",
             "pagefile", "peak_pagefile", "private")
        ]

    class Power(c.Structure):
        _fields_ = [(k, c.c_ubyte) for k in ("ac", "flags", "percent", "saver")] + [
            ("life", w.DWORD), ("full_life", w.DWORD)]

    class PdhUnion(c.Union):
        _fields_ = [("value", c.c_double), ("long_value", c.c_longlong)]

    class PdhValue(c.Structure):
        pass

    PdhValue._fields_ = [("status", w.DWORD), ("data", PdhUnion)]

    def __init__(self):
        self.k = c.WinDLL("kernel32", use_last_error=True)
        self.p = c.WinDLL("psapi", use_last_error=True)
        self.pdh = c.WinDLL("pdh", use_last_error=True)
        self.k.OpenProcess.argtypes = [w.DWORD, w.BOOL, w.DWORD]
        self.k.OpenProcess.restype = w.HANDLE
        self.k.CloseHandle.argtypes = [w.HANDLE]
        self.k.GetProcessTimes.argtypes = [w.HANDLE] + [c.POINTER(w.FILETIME)] * 4
        self.p.GetProcessMemoryInfo.argtypes = [w.HANDLE, c.POINTER(self.ProcessMem), w.DWORD]
        self.pdh.PdhOpenQueryW.argtypes = [w.LPCWSTR, c.c_size_t, c.POINTER(w.HANDLE)]
        self.pdh.PdhAddEnglishCounterW.argtypes = [w.HANDLE, w.LPCWSTR, c.c_size_t, c.POINTER(w.HANDLE)]
        self.pdh.PdhCollectQueryData.argtypes = [w.HANDLE]
        self.pdh.PdhGetFormattedCounterValue.argtypes = [
            w.HANDLE, w.DWORD, c.POINTER(w.DWORD), c.POINTER(self.PdhValue)]
        self.pdh.PdhCloseQuery.argtypes = [w.HANDLE]
        self.query = w.HANDLE()
        if self.pdh.PdhOpenQueryW(None, 0, c.byref(self.query)):
            raise RuntimeError("PDH query unavailable")
        self.counters = {}
        counter_paths = {
            "cpu_performance_percent": r"\Processor Information(_Total)\% Processor Performance",
            "cpu_reported_base_mhz": r"\Processor Information(_Total)\Processor Frequency",
        }
        for i in range(os.cpu_count() or 1):
            counter_paths[f"logical_{i}"] = rf"\Processor Information(0,{i})\% Processor Time"
        for key, path in counter_paths.items():
            handle = w.HANDLE()
            if not self.pdh.PdhAddEnglishCounterW(self.query, path, 0, c.byref(handle)):
                self.counters[key] = handle
        self.pdh.PdhCollectQueryData(self.query)
        self.last_system = None
        self.handles, self.last_process = {}, {}

    @staticmethod
    def ft(value):
        return (value.dwHighDateTime << 32) | value.dwLowDateTime

    def process(self, pid, prefix, now):
        if not pid:
            return {}
        if pid not in self.handles:
            handle = self.k.OpenProcess(0x400 | 0x10, False, pid)
            if not handle:
                return {}
            self.handles[pid] = handle
        handle = self.handles[pid]
        result = {}
        times = [w.FILETIME() for _ in range(4)]
        if self.k.GetProcessTimes(handle, *[c.byref(v) for v in times]):
            cpu = (self.ft(times[2]) + self.ft(times[3])) / 1e7
            previous = self.last_process.get(pid)
            self.last_process[pid] = (now, cpu)
            if previous and now > previous[0]:
                cores = (cpu - previous[1]) / (now - previous[0])
                result[prefix + "_cpu_core_percent"] = cores * 100
                result[prefix + "_cpu_machine_percent"] = cores * 100 / (os.cpu_count() or 1)
        mem = self.ProcessMem()
        mem.cb = c.sizeof(mem)
        if self.p.GetProcessMemoryInfo(handle, c.byref(mem), c.sizeof(mem)):
            result.update({prefix + "_working_mib": mem.working / 1048576,
                           prefix + "_private_mib": mem.private / 1048576})
        return result

    def sample(self, game_pid):
        result = {}
        idle, kernel, user = w.FILETIME(), w.FILETIME(), w.FILETIME()
        if self.k.GetSystemTimes(c.byref(idle), c.byref(kernel), c.byref(user)):
            system = (self.ft(idle), self.ft(kernel) + self.ft(user))
            if self.last_system:
                total = system[1] - self.last_system[1]
                if total > 0:
                    result["cpu_total_percent"] = 100 * (1 - (system[0] - self.last_system[0]) / total)
            self.last_system = system
        self.pdh.PdhCollectQueryData(self.query)
        logical = []
        for key, handle in self.counters.items():
            value = self.PdhValue()
            # DOUBLE | NOCAP100: boosted performance is allowed to exceed 100%.
            rc = self.pdh.PdhGetFormattedCounterValue(handle, 0x200 | 0x8000, None, c.byref(value))
            if rc == 0 and value.status in (0, 1):
                if key.startswith("logical_"):
                    logical.append(value.data.value)
                else:
                    result[key] = value.data.value
        if logical:
            result["cpu_busiest_logical_percent"] = max(logical)
        if "cpu_reported_base_mhz" in result and "cpu_performance_percent" in result:
            result["cpu_os_estimated_effective_mhz"] = result["cpu_reported_base_mhz"] * result["cpu_performance_percent"] / 100
        mem = self.Mem()
        mem.length = c.sizeof(mem)
        if self.k.GlobalMemoryStatusEx(c.byref(mem)):
            result.update(ram_used_mib=(mem.total - mem.available) / 1048576,
                          ram_available_mib=mem.available / 1048576, ram_total_mib=mem.total / 1048576)
        power = self.Power()
        if self.k.GetSystemPowerStatus(c.byref(power)):
            result.update(ac_online=power.ac, battery_percent=power.percent)
        now = time.perf_counter()
        result.update(self.process(game_pid, "game", now))
        result.update(self.process(os.getpid(), "collector", now))
        return result

    def close(self):
        self.pdh.PdhCloseQuery(self.query)
        for handle in self.handles.values():
            self.k.CloseHandle(handle)


HARDWARE_FIELDS = [
    "epoch_ms", "sample_ms", "game_pid", "cpu_total_percent", "cpu_busiest_logical_percent",
    "cpu_performance_percent", "cpu_reported_base_mhz", "cpu_os_estimated_effective_mhz",
    "gpu_percent", "gpu_memory_controller_percent", "gpu_graphics_mhz", "gpu_sm_mhz",
    "gpu_memory_mhz", "gpu_used_mib", "gpu_total_mib", "gpu_watts", "gpu_temp_c",
    "ram_used_mib", "ram_available_mib", "ram_total_mib", "ac_online", "battery_percent",
    "game_cpu_core_percent", "game_cpu_machine_percent", "game_working_mib", "game_private_mib",
    "collector_cpu_core_percent", "collector_cpu_machine_percent", "collector_working_mib",
    "collector_private_mib",
]


def capture(args):
    output = Path(args.output)
    output.mkdir(parents=True, exist_ok=True)
    windows, nvml = Windows(), None
    errors = {}
    try:
        nvml = Nvml(args.nvml)
    except Exception as error:
        errors["nvml"] = str(error)
    write_json(output / "collector.json", {
        "pid": os.getpid(), "interval_ms": args.interval_ms, "logical_cpus": os.cpu_count(),
        "cpu_power": "unavailable: no hardware sensor provider",
        "cpu_clock": "OS performance estimate, not direct per-core hardware clock",
        "gpu_scope": "device 0, device-wide, NVML utilization averages over driver sampling window",
        "errors": errors,
    })
    began, game_pid, count = time.perf_counter(), None, 0
    try:
        with (output / "hardware.csv").open("x", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=HARDWARE_FIELDS)
            writer.writeheader()
            while not (output / "stop-collector").exists() and time.perf_counter() - began < args.timeout:
                start = time.perf_counter()
                if game_pid is None and (output / "game.json").exists():
                    try:
                        game_pid = int(read_json(output / "game.json")["pid"])
                    except (ValueError, OSError):
                        pass  # Initial atomic write may still be in progress.
                row = {"epoch_ms": round(time.time() * 1000), "game_pid": game_pid}
                row.update(windows.sample(game_pid))
                if nvml:
                    row.update(nvml.sample())
                row["sample_ms"] = (time.perf_counter() - start) * 1000
                writer.writerow(row)
                stream.flush()
                count += 1
                # Interruptible by marker at the next <=200ms sample.
                time.sleep(max(0, args.interval_ms / 1000 - (time.perf_counter() - start)))
    finally:
        windows.close()
        if nvml:
            nvml.close()
        write_json(output / "collector-finished.json", {"samples": count, "seconds": time.perf_counter() - began})


def read_csv(path):
    with Path(path).open(encoding="utf-8-sig", newline="") as stream:
        return list(csv.DictReader(stream))


def stats(values):
    values = sorted(v for v in values if v is not None and math.isfinite(v))
    if not values:
        return None
    return dict(n=len(values), mean=st.mean(values), median=st.median(values),
                p95=values[max(0, math.ceil(len(values) * .95) - 1)], max=values[-1], min=values[0])


def values(rows, key):
    return [float(row[key]) for row in rows if row.get(key) not in ("", None)]


def timeline_lookup(phases, epoch):
    times = [int(p["epoch_ms"]) for p in phases]
    index = bisect.bisect_right(times, epoch) - 1
    return phases[index] if index >= 0 else None


def thread_summary(rows):
    grouped = {}
    for row in rows:
        if row["phase"] not in ("PRE", "TRIAL") or int(row["trial"]) < 5 or not int(row["budget"]):
            continue
        key = (row["phase"], int(row["budget"]), int(row["id"]))
        item = grouped.setdefault(key, dict(phase=key[0], budget=key[1], id=key[2], role=row["role"],
                                           names=set(), samples=0, cpu_ms=0., interval_ms=0.))
        item["names"].add(row["name"])
        item["samples"] += 1
        item["cpu_ms"] += float(row["cpu_ms"])
        item["interval_ms"] += float(row["interval_ms"])
    result = []
    for item in grouped.values():
        item["names"] = " | ".join(sorted(item["names"]))
        item["one_core_percent"] = 100 * item["cpu_ms"] / item["interval_ms"] if item["interval_ms"] else 0
        result.append(item)
    return sorted(result, key=lambda item: (-item["budget"], item["phase"], -item["one_core_percent"]))

def pipeline_summary(checkpoints, upload_frames, phases=("PRE", "TRIAL"), first_trial=5):
    """Boundary deltas, not per-frame samples. Finished work can have begun in an earlier phase."""
    result = []
    for before, after in zip(checkpoints, checkpoints[1:]):
        if before["phase"] not in phases or int(before["trial"]) < first_trial:
            continue
        keys = ("started", "completed", "failed", "compile_nanos", "upload_calls", "failed_uploads", "bytes", "upload_nanos")
        deltas = {key: int(after[key]) - int(before[key]) for key in keys}
        if any(value < 0 for value in deltas.values()):
            raise RuntimeError("Native rendering counters decreased within one process")
        frames = [row for row in upload_frames if all(row[k] == before[k] for k in ("phase", "trial", "budget"))]
        result.append(dict(phase=before["phase"], trial=int(before["trial"]), budget=int(before["budget"]),
                           in_flight_at_start=int(before["in_flight"]), in_flight_at_end=int(after["in_flight"]),
                           **deltas, upload_frame_driver_ms=stats(values(frames, "driver_call_ms")),
                           upload_frame_bytes=stats(values(frames, "bytes"))))
    return result


def stage_deltas(checkpoints, phases=("PRE", "TRIAL"), first_trial=5):
    """Cumulative snapshots at boundaries. Do not subtract running maxima or sum nested spans."""
    result = []
    keys = ("calls", "wallNanos", "cpuSamples", "cpuNanos", "allocationSamples", "allocatedBytes", "units", "bytes")
    for before, after in zip(checkpoints, checkpoints[1:]):
        if before["phase"] not in phases or before["trial"] < first_trial:
            continue
        old = {(r["stage"], r["role"]): r for r in before["stages"]}
        for row in after["stages"]:
            start = old.get((row["stage"], row["role"]), {})
            diff = {key: row[key] - start.get(key, 0) for key in keys}
            if any(value < 0 for value in diff.values()):
                raise RuntimeError("Mod stage counters decreased")
            if diff["calls"]:
                result.append(dict(phase=before["phase"], trial=before["trial"], budget=before["budget"],
                                   stage=row["stage"], role=row["role"], **diff))
    return result


def stage_report(root):
    root = Path(root)
    data = read_json(root / "mod-stages.json")
    rows = data["rows"]
    observed = {r["stage"] for r in rows}
    missing = [s for s in data["expected_stages"] if s not in observed]
    def number(value):
        return "N/A" if value is None else f"{value:.3f}"
    lines = ["# Mod 工作阶段", "", "进程累计，包含加载阶段。各阶段为包含子调用的耗时，不能相加；CPU 来自执行线程计数器。",
             "Windows 短阶段 CPU 计数粒度较粗，可能读到 0 或略大于墙钟；不把 0 解释为不消耗 CPU。",
             "分配量不是常驻内存或峰值；文件字节为成功缓存载荷，不含目录、标签等元数据，也不是物理磁盘吞吐。",
             "调用计数包含异常退出；完成的工作量另列。未走到的阶段不表示零消耗。", "",
             "| 阶段 | 线程角色 | 调用 | 总耗时 ms | CPU ms | 最大单次 ms | 分配 MiB | 工作量 | 载荷 KiB |",
             "|---|---|---:|---:|---:|---:|---:|---:|---:|"]
    for row in sorted(rows, key=lambda r: -r["wallNanos"]):
        lines.append(f"| {row['stage']} | {row['role']} | {row['calls']} | {row['wallNanos']/1e6:.3f} | "
                     f"{number(row['cpuNanos']/1e6 if row['cpuSamples'] else None)} | {row['maxWallNanos']/1e6:.3f} | "
                     f"{number(row['allocatedBytes']/1048576 if row['allocationSamples'] else None)} | "
                     f"{row['units']} | {row['bytes']/1024:.3f} |")
    lines += ["", "本负载未覆盖：" + (", ".join(missing) or "无"), "", data["scope"],
              "", ("显卡缓冲提交另见 REPORT.md / render-pipeline.csv。" if (root / "render-pipeline.csv").exists()
                    else "本功能烟测的显卡提交计数在 gradle.log 的 NATIVE_RENDER_METRICS_PASS 中；未记录逐阶段上传时间线。"),
              "本表不推断 GPU 执行时间。"]
    (root / "STAGES.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    if rows:
        with (root / "mod-stages.csv").open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
            writer.writeheader()
            writer.writerows(rows)
    return dict(observed=sorted(observed), not_exercised=missing, scope=data["scope"])


def report(args):
    root = Path(args.output)
    status = read_json(root / "telemetry-status.json")
    if not status["passed"]:
        raise RuntimeError("Game telemetry did not finish successfully")
    exits = read_json(root / "exit.json")
    if exits.get("gradle_exit") != 0 or exits.get("collector_exit") != 0:
        raise RuntimeError("Game or hardware collector exited unsuccessfully")
    phases = read_csv(root / "phases.csv")
    times = [int(p["epoch_ms"]) for p in phases]
    hardware = read_csv(root / "hardware.csv")
    for row in hardware:
        index = bisect.bisect_right(times, int(row["epoch_ms"])) - 1
        if index >= 0:
            row.update({key: phases[index][key] for key in ("phase", "trial", "budget")})
    jvm, ticks, gpu = [read_csv(root / name) for name in ("jvm.csv", "ticks.csv", "gpu-timeline.csv")]
    trials = read_csv(root / "trials.csv")
    result = dict(game=read_json(root / "game.json"), collector=read_json(root / "collector.json"),
                  scope="Rendering only; integrated server ticks indicate contention, not server building/network work.",
                  budgets={}, measurement_overhead=stats(values(hardware, "sample_ms")))
    if result["game"].get("pipeline_metrics_requested"):
        result["mod_stages"] = stage_report(root)
        checkpoints = [json.loads(line) for line in (root / "mod-stage-checkpoints.jsonl").read_text(encoding="utf-8").splitlines()]
        result["mod_stages"]["phase_deltas"] = stage_deltas(checkpoints)
    if result["game"].get("native_render_metrics_requested"):
        native = read_json(root / "native-render-metrics.json")
        totals = native["process_lifetime_totals"]
        if native["dropped_upload_frames"] or not totals["completed"] or not totals["uploads"]:
            raise RuntimeError("Native render probe missing, unsupported renderer, or dropped upload observations")
        if totals["failed"] or totals["failedUploads"]:
            raise RuntimeError("Native render probe observed compilation/upload failures")
        result["native_render"] = dict(
            totals=native, phases=pipeline_summary(read_csv(root / "render-pipeline.csv"),
                                                  read_csv(root / "vertex-uploads.csv")),
            note="Compilation spans sum completed calls including overlapping workers, not CPU or GPU time. "
                 "VertexBuffer bytes include non-terrain buffers but exclude shared sequential index growth. "
                 "Upload-frame statistics contain frames with uploads only; boundary-spanning work is reported at completion.")
    for budget in (4, 8, 16, 32, 64):
        group = [row for row in trials if row["warmup"].lower() == "false" and int(row["budget"]) == budget]
        if len(group) != 6:
            raise RuntimeError(f"Expected six formal trials for {budget}")
        ids = {int(row["trial"]) for row in group}
        item = {"render": {key: stats(values(group, key)) for key in (
            "last_mesh_ms", "pre_mean_fps", "mean_fps", "fps_drop_percent", "p95_ms", "p99_ms", "max_ms")},
            "phases": {}}
        for phase in ("PRE", "TRIAL"):
            def selected(rows):
                return [row for row in rows if row.get("phase") == phase
                        and int(row["trial"]) in ids and int(row["budget"]) == budget]
            hr, jr, tr, gr = map(selected, (hardware, jvm, ticks, gpu))
            phase_result = {"hardware": {key: stats(values(hr, key)) for key in HARDWARE_FIELDS[3:]},
                            "gpu_command_span_ms": stats(values(gr, "command_span_ms")),
                            "tick_body_ms": stats(values(tr, "body_ms")),
                            "tick_interval_ms": stats(values(tr, "interval_ms")),
                            "jvm": {key: stats(values(jr, key)) for key in (
                                "heap_used_mib", "heap_committed_mib", "heap_max_mib")}}
            # CPU time of each Java thread group, as % of one logical CPU; workers may exceed 100%.
            for key in ("render_cpu_ms", "server_cpu_ms", "workers_cpu_ms", "sampler_cpu_ms", "other_cpu_ms"):
                phase_result["jvm"][key.replace("_ms", "_core_percent")] = stats([
                    float(row[key]) * 100 / float(row["interval_ms"]) for row in jr if float(row["interval_ms"]) > 0])
            # Count actual tick completions across full phase windows (do not invert average MSPT).
            window_ms = 0
            for i, p in enumerate(phases[:-1]):
                if p["phase"] == phase and int(p["trial"]) in ids and int(p["budget"]) == budget:
                    window_ms += times[i + 1] - times[i]
            phase_result["observed_tps"] = len(tr) * 1000 / window_ms if window_ms else None
            phase_result["tick_count"] = len(tr)
            phase_result["window_ms"] = window_ms
            item["phases"][phase] = phase_result
        result["budgets"][str(budget)] = item
    result["gc_run"] = {"collections": int(jvm[-1]["gc_count"]) - int(jvm[0]["gc_count"]),
                        "reported_collection_ms": int(jvm[-1]["gc_time_ms"]) - int(jvm[0]["gc_time_ms"])}
    write_json(root / "telemetry-summary.json", result)
    if (root / "threads.csv").exists():
        thread_rows = thread_summary(read_csv(root / "threads.csv"))
        if not thread_rows:
            raise RuntimeError("No formal per-thread samples")
        with (root / "thread-summary.csv").open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=list(thread_rows[0]))
            writer.writeheader()
            writer.writerows(thread_rows)
    lines = ["# Render telemetry", "", f"Workload: {result['game']['workload']}",
             f"Refresh order: {result['game'].get('refresh_order', 'historical run; see configuration evidence')}; "
             f"offscreen budget: {result['game'].get('background_sections', 'unavailable')}",
             f"Visibility: {result['game'].get('visibility_layout', 'all pressure targets visible')}", "",
             f"Sampler reuse requested: {result['game'].get('sampler_reuse_requested', False)}; "
             f"GL verification (not performance mode): {result['game'].get('sampler_verification', False)}", "",
             f"Native compile/upload probe requested: {result['game'].get('native_render_metrics_requested', False)}. "
             "See native_render in telemetry-summary.json and raw render-pipeline.csv / vertex-uploads.csv.", "",
             "| budget | completion ms | baseline FPS | switch FPS | GPU baseline / switch % | GPU W (switch) | CPU % (switch) | TPS |",
             "|---|---|---|---|---|---|---|---|"]
    def num(value):
        return "N/A" if value is None else f"{value:.2f}"
    for budget, item in result["budgets"].items():
        r, pre, switch = item["render"], item["phases"]["PRE"], item["phases"]["TRIAL"]
        def metric(p, key):
            s = p["hardware"].get(key)
            return s["mean"] if s else None
        lines.append(f"| {budget} | {num(r['last_mesh_ms']['median'])} | {num(r['pre_mean_fps']['median'])} | "
                     f"{num(r['mean_fps']['median'])} | {num(metric(pre,'gpu_percent'))} / {num(metric(switch,'gpu_percent'))} | "
                     f"{num(metric(switch,'gpu_watts'))} | {num(metric(switch,'cpu_total_percent'))} | {num(switch['observed_tps'])} |")
    lines += ["", "GPU metrics are device-wide, not Minecraft-only. CPU package watts unavailable.",
              "CPU effective MHz is an OS estimate. GPU command span includes submission gaps and is not GPU busy time.",
              "JVM GC time is the MXBean collection-time estimate, not a measurement of stop-the-world pauses.",
              ("Thread roles retain stable IDs across task renames; thread-summary.csv shows each thread's CPU usage."
               if result["game"].get("thread_role_note") else
               "Java thread groups are sampled by current name; renamed render tasks can appear in other_cpu, not workers_cpu."),
              "Short trial NVML/CPU intervals can overlap phase edges; use longer budgets and repeated trials as primary evidence.",
              "TPS is tick completions / phase wall duration; MSPT is separately recorded. This is NOT a multiplayer building test.",
              "All raw CSVs and exact process ID are retained. See telemetry-summary.json for memory, thread CPU, clocks, GC and percentiles."]
    if "native_render" in result:
        lines += ["", "## 实际模型生成／显卡缓冲提交", "",
                  "每挡 6 次正式切换的中位数。模型为并行墙钟跨度之和，不是 CPU 时间；上传为驱动调用时间，不是 GPU 执行时间。",
                  "提交数／字节包含其他 VertexBuffer，不包含全部 GPU 操作。", "",
                  "| 每 tick | 模型完成数 | 模型总跨度 ms | 上传调用数 | 上传 MiB | 驱动调用 ms |",
                  "|---|---:|---:|---:|---:|---:|"]
        for budget in (4, 8, 16, 32, 64):
            rows = [r for r in result["native_render"]["phases"] if r["phase"] == "TRIAL" and r["budget"] == budget]
            def med(key, scale=1):
                s = stats([r[key]/scale for r in rows])
                return num(s["median"] if s else None)
            lines.append(f"| {budget} | {med('completed')} | {med('compile_nanos',1e6)} | "
                         f"{med('upload_calls')} | {med('bytes',1048576)} | {med('upload_nanos',1e6)} |")
    if "mod_stages" in result:
        lines += ["", "Mod 阶段明细见 [STAGES.md](STAGES.md)。其中未覆盖的缓存／结构路径需运行独立缓存夹具。",
                  "本报告硬件采集单次耗时中位数：" + num(result["measurement_overhead"]["median"]) + " ms；不等于全部探针对帧率的影响。"]
    (root / "REPORT.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))


def selftest():
    import unittest
    class Tests(unittest.TestCase):
        def test_percentiles(self):
            s = stats([4, 2, 1, 3, None, float("nan")])
            self.assertEqual(s["median"], 2.5)
            self.assertEqual(s["p95"], 4)
            self.assertEqual(s["n"], 4)

        def test_no_samples(self):
            self.assertIsNone(stats([]))

        def test_timeline(self):
            phases = [{"epoch_ms": "100", "phase": "PRE"}, {"epoch_ms": "120", "phase": "TRIAL"}]
            self.assertIsNone(timeline_lookup(phases, 99))
            self.assertEqual(timeline_lookup(phases, 100)["phase"], "PRE")
            self.assertEqual(timeline_lookup(phases, 120)["phase"], "TRIAL")

        def test_missing_not_zero(self):
            self.assertEqual(values([{"x": ""}, {"x": "0"}, {}], "x"), [0.0])

        def test_thread_aliases_keep_identity(self):
            rows = [dict(phase="TRIAL", trial="5", budget="16", id="12", name=name, role="worker",
                         interval_ms="250", cpu_ms=cpu) for name, cpu in
                    (("Worker-Main-2", "100"), ("rend_chk_rebuild", "150"))]
            result = thread_summary(rows)
            self.assertEqual(len(result), 1)
            self.assertEqual(result[0]["one_core_percent"], 50)
            self.assertIn("rend_chk_rebuild", result[0]["names"])

        def test_thread_warmup_excluded(self):
            self.assertEqual(thread_summary([dict(phase="TRIAL", trial="4", budget="16")]), [])

        def test_pipeline_exact_boundary_delta_not_average_of_counters(self):
            keys = ("started", "completed", "failed", "compile_nanos", "upload_calls", "failed_uploads", "bytes", "upload_nanos")
            before = dict.fromkeys(keys, "10")
            before.update(phase="TRIAL", trial="5", budget="16", in_flight="2")
            after = dict.fromkeys(keys, "14")
            after.update(phase="POST", trial="5", budget="16", in_flight="0")
            row = pipeline_summary([before, after], [dict(phase="TRIAL", trial="5", budget="16",
                                                          driver_call_ms="1.5", bytes="4096")])[0]
            self.assertEqual(row["bytes"], 4)
            self.assertEqual(row["in_flight_at_start"], 2)
            self.assertEqual(row["upload_frame_driver_ms"]["max"], 1.5)
            after["bytes"] = "0"
            with self.assertRaises(RuntimeError):
                pipeline_summary([before, after], [])
        def test_stage_delta_new_stage_and_missing_cpu(self):
            row = dict(stage="CACHE_WORKER_WAIT", role="CACHE_WORKER", calls=2, wallNanos=100,
                       cpuSamples=0, cpuNanos=0, allocationSamples=0, allocatedBytes=0, units=2, bytes=0)
            a = dict(phase="TRIAL", trial=5, budget=16, stages=[])
            b = dict(phase="SETTLE", trial=5, budget=16, stages=[row])
            diff = stage_deltas([a, b])[0]
            self.assertEqual(diff["wallNanos"], 100)
            self.assertEqual(diff["cpuSamples"], 0)
            with self.assertRaises(RuntimeError):
                stage_deltas([dict(a, stages=[row]), dict(b, stages=[dict(row, calls=1)])])
        def test_stage_report_missing_is_explicit(self):
            import tempfile
            with tempfile.TemporaryDirectory() as temp:
                write_json(Path(temp)/"mod-stages.json", dict(rows=[], expected_stages=["CACHE_READ"], scope="test"))
                self.assertEqual(stage_report(temp)["not_exercised"], ["CACHE_READ"])
    outcome = unittest.TextTestRunner().run(unittest.defaultTestLoader.loadTestsFromTestCase(Tests))
    if not outcome.wasSuccessful():
        raise SystemExit(1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["capture", "report", "stages", "selftest"])
    parser.add_argument("--output")
    parser.add_argument("--nvml", default="")
    parser.add_argument("--interval-ms", type=int, default=200)
    parser.add_argument("--timeout", type=int, default=1200)
    options = parser.parse_args()
    if options.mode != "selftest" and not options.output:
        parser.error("--output is required")
    if options.interval_ms < 100:
        parser.error("Do not sample faster than 100ms")
    {"capture": capture, "report": report, "stages": lambda a: stage_report(a.output), "selftest": lambda _: selftest()}[options.mode](options)
