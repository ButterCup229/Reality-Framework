"""Read-only Sodium probe analysis; writes one explicit summary, never runs Minecraft.

Usage: python summarize-sodium-followup.py RUN_DIRECTORY [--output FILE]
       python summarize-sodium-followup.py --self-test
Python standard library only. Raw evidence is never modified or silently overwritten.
"""
import argparse
import bisect
import csv
import json
import math
from pathlib import Path
import statistics
import unittest


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def read_csv(path):
    if not path.exists():
        return []
    with path.open(encoding="utf-8-sig", newline="") as stream:
        return list(csv.DictReader(stream))


def number(value):
    if value in (None, "") or isinstance(value, bool):
        return None
    result = float(value)
    return result if math.isfinite(result) else None


def stats(values):
    values = sorted(v for v in (number(v) for v in values) if v is not None)
    if not values:
        return {"n": 0, "mean": None, "median": None, "min": None, "max": None, "p95": None}
    return {"n": len(values), "mean": statistics.mean(values), "median": statistics.median(values),
            "min": values[0], "max": values[-1], "p95": values[math.ceil(len(values) * .95) - 1]}


def metric_stats(rows, keys):
    return {key: stats(row.get(key) for row in rows) for key in keys}


class Timeline:
    def __init__(self, rows):
        self.rows = rows
        self.times = [int(row["epoch_ms"]) for row in rows]
        if self.times != sorted(self.times):
            raise ValueError("Phase timeline must be chronological")

    def at(self, epoch):
        index = bisect.bisect_right(self.times, epoch) - 1
        return index if 0 <= index < len(self.rows) - 1 else None

    def window(self, trial, phase):
        found = [i for i, row in enumerate(self.rows[:-1])
                 if int(row["trial"]) == trial and row["phase"] == phase]
        if len(found) > 1:
            raise ValueError(f"Ambiguous phase window: trial {trial}, phase {phase}")
        return found[0] if found else None

    def contains_interval(self, index, start, end):
        # Strict enclosure and 1 ms safety margin address millisecond timestamp rounding.
        return (index is not None and start is not None and end is not None and end > start
                and start - 1 >= self.times[index] and end + 1 < self.times[index + 1])


JVM_CPU = ("render_cpu_ms", "server_cpu_ms", "workers_cpu_ms", "sampler_cpu_ms", "other_cpu_ms")
JVM_MEMORY = ("heap_used_mib", "heap_committed_mib", "heap_max_mib")
HARDWARE_DEVICE = ("gpu_percent", "gpu_memory_controller_percent", "gpu_graphics_mhz", "gpu_sm_mhz",
                   "gpu_memory_mhz", "gpu_used_mib", "gpu_watts", "gpu_temp_c", "ram_used_mib",
                   "ram_available_mib", "game_working_mib", "game_private_mib", "sample_ms")
HARDWARE_CPU = ("cpu_total_percent", "cpu_busiest_logical_percent", "cpu_os_estimated_effective_mhz",
                "game_cpu_core_percent", "game_cpu_machine_percent", "collector_cpu_core_percent")


def summarize_window(timeline, index, jvm, hardware, gpu, ticks):
    if index is None:
        return {"available": False, "reason": "No complete phase timeline window"}
    phase = timeline.rows[index]
    start, end = timeline.times[index:index + 2]

    def tagged(row):
        return (int(row["trial"]) == int(phase["trial"]) and row["phase"] == phase["phase"]
                and int(row.get("budget", 0)) == int(phase.get("budget", 0)))

    jr = [row for row in jvm if timeline.at(float(row["epoch_ms"])) == index and tagged(row)]
    jc = [row for row in jr if timeline.contains_interval(index,
          float(row["epoch_ms"]) - float(row["interval_ms"]), float(row["epoch_ms"]))]
    hr = [row for row in hardware if timeline.at(float(row["epoch_ms"])) == index]
    hc = [row for previous, row in zip(hardware, hardware[1:])
          if timeline.contains_interval(index, float(previous["epoch_ms"]),
               float(row["epoch_ms"]) + (number(row.get("sample_ms")) or 0))]
    gr = [row for row in gpu if timeline.at(float(row["epoch_ms"])) == index and tagged(row)]
    tr = [row for row in ticks if timeline.at(float(row["epoch_ms"])) == index and tagged(row)]
    covered = sum(float(row["interval_ms"]) for row in jc)
    cpu = {}
    for key in JVM_CPU:
        valid = [row for row in jc if number(row.get(key)) is not None]
        duration = sum(float(row["interval_ms"]) for row in valid)
        cpu[key] = {"samples": len(valid), "cpu_ms": sum(float(row[key]) for row in valid) if valid else None,
                    "covered_interval_ms": duration,
                    "weighted_one_core_percent": (100 * sum(float(row[key]) for row in valid) / duration
                                                  if duration else None),
                    "interval_core_percent": stats(100 * float(row[key]) / float(row["interval_ms"])
                                                    for row in valid)}
    return {
        "available": True, "start_epoch_ms": start, "end_epoch_ms": end, "window_ms": end - start,
        "sample_counts": {"jvm_points": len(jr), "jvm_complete_intervals": len(jc),
                          "jvm_boundary_intervals_rejected": len(jr) - len(jc),
                          "hardware_points": len(hr), "hardware_complete_cpu_intervals": len(hc),
                          "gpu_tagged_command_spans": len(gr), "ticks": len(tr)},
        "jvm_cpu_covered_ms": covered, "jvm_cpu": cpu, "jvm_memory": metric_stats(jr, JVM_MEMORY),
        "hardware_device_coarse": metric_stats(hr, HARDWARE_DEVICE),
        "hardware_cpu_complete_intervals": metric_stats(hc, HARDWARE_CPU),
        "gpu_frame_command_span_ms": stats(row.get("command_span_ms") for row in gr),
        "tick_body_ms": stats(row.get("body_ms") for row in tr),
        "tick_interval_ms": stats(row.get("interval_ms") for row in tr),
        "observed_tick_completions_per_second": len(tr) * 1000 / (end - start) if end > start and ticks else None,
    }


def variant(row, kind):
    if kind == "refresh":
        if not isinstance(row.get("backpressure"), bool):
            raise ValueError("Missing boolean backpressure variant")
        return "backpressure-on" if row["backpressure"] else "backpressure-off"
    if isinstance(row.get("automaticWorkAllocation"), bool):
        if row.get("backend") != "sodium" or row.get("skipEmptyPasses") is not None:
            raise ValueError("Work-allocation comparison must isolate one Sodium admission policy")
        return "auto-work" if row["automaticWorkAllocation"] else "fixed-work"
    if isinstance(row.get("skipEmptyPasses"), bool):
        if row.get("backend") != "sodium":
            raise ValueError("Empty-pass followup must use Sodium in both variants")
        return "skip-empty-passes" if row["skipEmptyPasses"] else "empty-passes"
    if row.get("followup"):
        raise ValueError("Followup trial has no skipEmptyPasses flag")
    if row.get("backend") not in ("legacy", "sodium"):
        raise ValueError("Unknown peek backend")
    return row["backend"]


def stage_deltas(row):
    before = {(r["stage"], r["role"]): r for r in row.get("stagesBefore", [])}
    result = []
    keys = ("calls", "wallNanos", "cpuSamples", "cpuNanos", "allocationSamples", "allocatedBytes", "units", "bytes")
    for after in row.get("stagesAfter", []):
        old = before.get((after["stage"], after["role"]), {})
        diff = {key: after.get(key, 0) - old.get(key, 0) for key in keys}
        if any(v < 0 for v in diff.values()):
            raise ValueError("Stage cumulative counters decreased")
        if any(diff.values()):
            result.append({"stage": after["stage"], "role": after["role"], **diff})
    return result


def group_trials(trials):
    buckets = {}
    for row in trials:
        buckets.setdefault((row["variant"], row["phase"]), []).append(row)
    result = []
    for (name, phase), rows in sorted(buckets.items()):
        measurements = {key for row in rows for key in row["measurements"]}
        windows = [row["telemetry"] for row in rows if row["telemetry"]["available"]]
        counts = {key: sum(w["sample_counts"][key] for w in windows)
                  for key in windows[0]["sample_counts"]} if windows else {}
        result.append({"variant": name, "phase": phase, "trial_count": len(rows),
                       "trial_ids": [row["trial"] for row in rows], "sample_counts_total": counts,
                       "measurements_across_trials": {key: stats(row["measurements"].get(key) for row in rows)
                                                      for key in sorted(measurements)},
                       "jvm_cpu_across_trial_weighted_percent": {
                           key: stats(w["jvm_cpu"][key]["weighted_one_core_percent"] for w in windows)
                           for key in JVM_CPU},
                       "gpu_frame_command_span_across_trial_means_ms": stats(
                           w["gpu_frame_command_span_ms"]["mean"] for w in windows),
                       "hardware_device_across_trial_means": {
                           key: stats(w["hardware_device_coarse"][key]["mean"] for w in windows)
                           for key in HARDWARE_DEVICE},
                       "hardware_cpu_across_trial_means": {
                           key: stats(w["hardware_cpu_complete_intervals"][key]["mean"] for w in windows)
                           for key in HARDWARE_CPU}})
    return result


def summarize(root):
    root = root.resolve()
    run = read_json(root / "run.json")
    if run.get("status") != "passed" or run.get("sourceUnchanged") is not True:
        raise ValueError("Only passed, source-unchanged runs can be summarized")
    files = [name for name in ("peek-comparison.json", "sodium-refresh.json") if (root / name).exists()]
    if len(files) != 1:
        raise ValueError("Expected exactly one peek-comparison.json or sodium-refresh.json")
    kind = "peek" if files[0].startswith("peek") else "refresh"
    rows = read_json(root / files[0])
    if (root / "telemetry-status.json").exists() and not read_json(root / "telemetry-status.json").get("passed"):
        raise ValueError("Telemetry did not complete successfully")
    timeline = Timeline(read_csv(root / "phases.csv"))
    jvm, hardware, gpu, ticks = [read_csv(root / name) for name in
                                ("jvm.csv", "hardware.csv", "gpu-timeline.csv", "ticks.csv")]
    trials, seen = [], set()
    for row in rows:
        trial = int(row["trial"])
        if trial < 2 or row.get("warmup") is True:
            continue
        phase = row["phase"] if kind == "peek" else "TRIAL"
        if (trial, phase) in seen:
            raise ValueError("Duplicate trial and phase")
        seen.add((trial, phase))
        measurements = {key: value for key, value in row.items()
                        if isinstance(value, (int, float)) and not isinstance(value, bool)
                        and key != "trial" and not key.endswith("Cumulative") and math.isfinite(value)}
        trials.append({"trial": trial, "variant": variant(row, kind), "phase": phase,
                       "measurements": measurements, "stage_deltas": stage_deltas(row),
                       "telemetry": summarize_window(timeline, timeline.window(trial, phase),
                                                     jvm, hardware, gpu, ticks)})
    if not trials:
        raise ValueError("No non-warmup trials")
    warnings = []
    if any(row["telemetry"].get("sample_counts", {}).get("jvm_complete_intervals", 0) == 0 for row in trials):
        warnings.append("Some phases have no completely contained JVM CPU sample; missing is not zero CPU.")
    if not timeline.rows:
        warnings.append("No telemetry timeline; only probe boundary measurements are available.")
    if kind == "refresh":
        warnings.append("Check fixture revision: older refresh probes tagged RESTORE after source restoration, so TRIAL telemetry can include restoration CPU.")
    if (root / "collector.json").exists() and read_json(root / "collector.json").get("errors"):
        warnings.append("Hardware collector reported unavailable sensors; consult collector metadata.")
    return {"schema": 1, "run_directory": str(root), "kind": kind,
            "run_status": run["status"], "source_unchanged": run["sourceUnchanged"],
            "command": run.get("command"), "warmup_rule": "Exclude trial < 2 and explicitly marked warmups",
            "excluded_rows": len(rows) - len(trials), "measured_rows": len(trials),
            "scope": {
                "group_statistics": "Equal-weight trial statistics, not a pooled frame percentile. Raw sample counts and each trial are preserved.",
                "cpu": "JVM CPU samples use only complete phase/trial intervals with a 1 ms boundary guard. Core percentages are one logical CPU; worker totals may exceed 100%. Windows counters are quantized.",
                "hardware_cpu": "Previous/current hardware timestamps must fit one phase; OS counters can still have their own internal cadence.",
                "device_gpu": "Device-wide coarse NVML samples, not Minecraft-only. Driver averaging windows can cross phase boundaries even when timestamp is inside.",
                "gpu_timeline": "Queries retain submission phase. Whole-frame GPU command-timeline span can include CPU submission gaps; not pure GPU busy time or peek-only cost.",
                "gpu_cumulative": "gpuBefore/gpuAfter deliberately excluded: delayed asynchronous results can cross phase boundaries.",
                "stage_deltas": "Inclusive measured stage deltas; overlapping/nested spans cannot be summed as total CPU or elapsed duration.",
                "causality": "These are descriptive measurements, not a bottleneck diagnosis or proof of a causal speedup."},
            "warnings": warnings, "groups": group_trials(trials), "trials": trials,
            "game": read_json(root / "game.json") if (root / "game.json").exists() else None,
            "collector": read_json(root / "collector.json") if (root / "collector.json").exists() else None}


class SelfTest(unittest.TestCase):
    def test_missing_and_percentile(self):
        self.assertEqual(stats([1, 4, None, "", float("nan"), 2, 3])["median"], 2.5)
        self.assertEqual(stats([])["n"], 0)
        self.assertIsNone(stats([])["mean"])

    def test_complete_interval_filter(self):
        timeline = Timeline([dict(epoch_ms="100", trial="2", phase="cold", budget="16"),
                             dict(epoch_ms="500", trial="2", phase="steady", budget="16"),
                             dict(epoch_ms="1000", trial="2", phase="END", budget="16")])
        base = dict(trial="2", phase="cold", budget="16", interval_ms="250", render_cpu_ms="125")
        jvm = [dict(base, epoch_ms="300"), dict(base, epoch_ms="400")]
        result = summarize_window(timeline, 0, jvm, [], [], [])
        self.assertEqual(result["sample_counts"]["jvm_boundary_intervals_rejected"], 1)
        self.assertEqual(result["jvm_cpu"]["render_cpu_ms"]["weighted_one_core_percent"], 50)
        self.assertIsNone(result["jvm_cpu"]["workers_cpu_ms"]["weighted_one_core_percent"])

    def test_variant_identity(self):
        self.assertEqual(variant(dict(backend="sodium", automaticWorkAllocation=True), "peek"), "auto-work")
        self.assertEqual(variant(dict(backend="sodium", automaticWorkAllocation=False), "peek"), "fixed-work")
        with self.assertRaises(ValueError):
            variant(dict(backend="legacy", automaticWorkAllocation=True), "peek")
        self.assertEqual(variant(dict(backend="sodium", skipEmptyPasses=False), "peek"), "empty-passes")
        self.assertEqual(variant(dict(backend="sodium", skipEmptyPasses=True), "peek"), "skip-empty-passes")
        self.assertEqual(variant(dict(backend="legacy"), "peek"), "legacy")
        self.assertEqual(variant(dict(backpressure=False), "refresh"), "backpressure-off")
        with self.assertRaises(ValueError):
            variant(dict(backend="sodium", followup=True), "peek")

    def test_warmups_and_equal_weight_trials(self):
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "run.json").write_text(json.dumps(dict(status="passed", sourceUnchanged=True)), encoding="utf-8")
            rows = [dict(trial=t, warmup=t < 2, backend="sodium", phase="cold", elapsedMs=100 if t < 2 else t)
                    for t in range(4)]
            (root / "peek-comparison.json").write_text(json.dumps(rows), encoding="utf-8")
            result = summarize(root)
            self.assertEqual(result["excluded_rows"], 2)
            self.assertEqual(result["groups"][0]["measurements_across_trials"]["elapsedMs"]["mean"], 2.5)
            self.assertFalse(result["trials"][0]["telemetry"]["available"])

    def test_stage_deltas(self):
        row = dict(stagesBefore=[dict(stage="X", role="WORKER", calls=3, wallNanos=10)],
                   stagesAfter=[dict(stage="X", role="WORKER", calls=4, wallNanos=12)])
        self.assertEqual(stage_deltas(row)[0]["wallNanos"], 2)
        row["stagesAfter"][0]["calls"] = 1
        with self.assertRaises(ValueError):
            stage_deltas(row)

    def test_refresh_input_and_failed_run(self):
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "run.json").write_text(json.dumps(dict(status="passed", sourceUnchanged=True)), encoding="utf-8")
            rows = [dict(trial=t, warmup=t < 2, backpressure=bool(t % 2), lastNewMeshMs=100 + t)
                    for t in range(4)]
            (root / "sodium-refresh.json").write_text(json.dumps(rows), encoding="utf-8")
            result = summarize(root)
            self.assertEqual(result["kind"], "refresh")
            self.assertEqual(result["measured_rows"], 2)
            self.assertEqual({row["phase"] for row in result["trials"]}, {"TRIAL"})
            (root / "run.json").write_text(json.dumps(dict(status="failed", sourceUnchanged=True)), encoding="utf-8")
            with self.assertRaises(ValueError):
                summarize(root)

    def test_hardware_sampling_finish_must_fit(self):
        timeline = Timeline([dict(epoch_ms="100", trial="2", phase="cold", budget="16"),
                             dict(epoch_ms="500", trial="2", phase="END", budget="16")])
        hardware = [dict(epoch_ms="200", sample_ms="1", game_cpu_core_percent="20"),
                    dict(epoch_ms="490", sample_ms="12", game_cpu_core_percent="30")]
        result = summarize_window(timeline, 0, [], hardware, [], [])
        self.assertEqual(result["sample_counts"]["hardware_complete_cpu_intervals"], 0)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", nargs="?", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        outcome = unittest.TextTestRunner(verbosity=2).run(unittest.defaultTestLoader.loadTestsFromTestCase(SelfTest))
        raise SystemExit(0 if outcome.wasSuccessful() else 1)
    if args.run is None:
        parser.error("RUN_DIRECTORY is required unless --self-test is used")
    output = args.output or args.run / "summary.json"
    result = summarize(args.run)
    with output.open("x", encoding="utf-8") as stream:
        json.dump(result, stream, ensure_ascii=False, indent=2, allow_nan=False)
        stream.write("\n")
    print(f"Summary: {output.resolve()} ({result['measured_rows']} measured rows)")
    for group in result["groups"]:
        metrics = group["measurements_across_trials"]
        elapsed = metrics.get("elapsedMs", metrics.get("lastNewMeshMs", {})).get("median")
        p95 = metrics.get("p95FrameMs", metrics.get("p95Ms", {})).get("median")
        print(f"{group['variant']:20} {group['phase']:16} trials={group['trial_count']} elapsed_median_ms={elapsed} frame_p95_trial_median_ms={p95}")


if __name__ == "__main__":
    main()
