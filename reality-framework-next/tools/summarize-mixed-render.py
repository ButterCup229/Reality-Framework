"""Validate and summarize the isolated mixed-view workload, never the all-visible workload.
No third-party packages. Runtime counters and raw phase checkpoints stay next to this report.
"""
import argparse
import importlib.util
import json
import hashlib
import statistics
import sys
import unittest
from pathlib import Path

MODES = ("NEAR16", "VISIBLE16", "VISIBLE4", "LOW4")
SCENARIOS = ("INTERLEAVED", "BACKLOG", "EARLY_TURN")


def validate(rows, repeats):
    expected = 4 + 12 * repeats
    if len(rows) != expected or [r["trial"] for r in rows] != list(range(expected)):
        raise ValueError("Missing, duplicate or out-of-order trials")
    if sum(bool(r["warmup"]) for r in rows) != 4 or not all(r["warmup"] for r in rows[:4]):
        raise ValueError("Invalid warm-up coverage")
    for r in rows:
        if (r["targets"], r["front_visible"], r["dispatched"]) != (512, 256, 512):
            raise ValueError("Wrong or incomplete workload")
        if r["mode"] not in MODES or r["scenario"] not in SCENARIOS:
            raise ValueError("Unknown schedule or scenario")
        if (r["budget"], r["background"]) != {"NEAR16": (16, 16), "VISIBLE16": (16, 16),
                                              "VISIBLE4": (16, 4), "LOW4": (4, 4)}[r["mode"]]:
            raise ValueError("Wrong schedule parameters")
        if r["queue_drained_ms"] is None or r["all_ready_ms"] < r["queue_drained_ms"]:
            raise ValueError("Queue completion mistaken for mesh completion")
        if r["turn_ms"] is None or r["back_ready_after_turn_ms"] < 0 or r["return_ready_ms"] < 0:
            raise ValueError("Missing camera recovery evidence")
        if r["scenario"] != "EARLY_TURN" and (r["front_ready_ms"] is None or r["turn_ms"] < r["front_ready_ms"]):
            raise ValueError("Missing foreground completion")
        if r["pre"]["samples"] < 1 or r["frames"]["samples"] < 1:
            raise ValueError("Missing frame evidence")
    for scenario in SCENARIOS:
        for mode in MODES:
            if len([r for r in rows if not r["warmup"] and r["mode"] == mode and r["scenario"] == scenario]) != repeats:
                raise ValueError("Missing balanced formal repeats")


def summarize(rows):
    result = []
    for scenario in SCENARIOS:
        for mode in MODES:
            group = [r for r in rows if not r["warmup"] and r["scenario"] == scenario and r["mode"] == mode]
            summary = dict(scenario=scenario, mode=mode, n=len(group))
            for key in ("first_front_ms", "front_ready_ms", "queue_drained_ms", "turn_ms", "back_ready_after_turn_ms",
                        "return_ready_ms", "all_ready_ms", "dispatch_wall_ms", "back_ready_before_turn", "scan_mean_ms", "scan_max_ms"):
                values = [r[key] for r in group if r[key] is not None]
                summary[key] = dict(n=len(values), median=statistics.median(values) if values else None,
                                    min=min(values) if values else None, max=max(values) if values else None)
            for label in ("pre", "front", "back", "return", "frames"):
                values = [r[label] for r in group if r[label]["samples"]]
                summary[label] = dict(n=len(values), **{key: statistics.median([v[key] for v in values]) if values else None
                                                       for key in ("fps", "p95_ms", "max_ms")})
            result.append(summary)
    return result


def report(root, repeats):
    text = (root / "gradle.log").read_text(encoding="utf-8-sig", errors="replace")
    if "MIXED_PRESSURE_PASS " not in text or "MIXED_PRESSURE_FAIL" in text:
        raise ValueError("Not a successful complete mixed-view run")
    status=json.loads((root / "telemetry-status.json").read_text(encoding="utf-8-sig"))
    exits=json.loads((root / "exit.json").read_text(encoding="utf-8-sig"))
    if not status["passed"] or exits.get("gradle_exit") != 0 or exits.get("collector_exit") != 0:
        raise ValueError("Unsuccessful telemetry/game/collector completion")
    rows = [json.loads(line) for line in (root / "mixed-trials.jsonl").read_text(encoding="utf-8-sig").splitlines() if line]
    validate(rows, repeats)
    summary = summarize(rows)
    spec = importlib.util.spec_from_file_location("render_telemetry", Path(__file__).with_name("render-telemetry.py"))
    helper = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(helper)
    stages = helper.stage_report(root) if (root / "mod-stages.json").exists() else None
    checkpoints = [json.loads(line) for line in (root / "mod-stage-checkpoints.jsonl").read_text(encoding="utf-8").splitlines()] if (root / "mod-stage-checkpoints.jsonl").exists() else []
    phases=("PRE","FRONT","BACK","RETURN")
    deltas = helper.stage_deltas(checkpoints, phases=phases, first_trial=4)
    pipeline = helper.pipeline_summary(helper.read_csv(root / "render-pipeline.csv"), helper.read_csv(root / "vertex-uploads.csv"), phases=phases, first_trial=4) if (root / "render-pipeline.csv").exists() else []
    if (root / "native-render-metrics.json").exists():
        native = helper.read_json(root / "native-render-metrics.json")
        totals=native["process_lifetime_totals"]
        if native["dropped_upload_frames"] or not totals["completed"] or not totals["uploads"] or totals["failed"] or totals["failedUploads"]:
            raise ValueError("Missing/failed native rendering observations")
    else:
        native = None
    inputs=[Path(__file__),Path(__file__).with_name("render-telemetry.py"), root/"gradle.log",root/"mixed-trials.jsonl",root/"mixed-frames.csv",root/"phases.csv"]
    analysis_hashes={str(p.resolve()):hashlib.sha256(p.read_bytes()).hexdigest() for p in inputs}
    result = dict(summary=summary, trials=rows, stages=stages, phase_deltas=deltas, native_phases=pipeline, native=native, analysis_hashes=analysis_hashes)
    (root / "mixed-summary.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    def num(v):
        return "未完成/未测" if v is None else f"{v:.2f}"
    lines = ["# 前后混合视野：原生渲染对照", "", "512 个复杂切片，眼前与背后各 256；4 次预热，其后每种组合 " + str(repeats) + " 次。",
             "同一 JVM 交错策略；不同策略最终几何完全相同。视锥及已上传模型身份实际检查，不强制后台生成。", "",
             "NEAR16=近距16；VISIBLE16=只改排序；VISIBLE4=可见16/离屏4；LOW4=全程近距4。",
             "INTERLEAVED=前后任务交错；BACKLOG=256个背后任务先排队；EARLY_TURN=开始约400ms后转身，背后完成且队列清空后再转回。", "",
             "| 场景 | 策略 | 眼前完成 ms | 通知清空 ms | 转身后背面就绪 ms | 转回补齐 ms | 全部就绪 ms | 眼前 P95 ms | 转身 P95 ms |", "|---|---|---:|---:|---:|---:|---:|---:|---:|"]
    for s in summary:
        lines.append("| " + " | ".join([s["scenario"], s["mode"], *[num(s[k]["median"]) for k in ("front_ready_ms", "queue_drained_ms", "back_ready_after_turn_ms", "return_ready_ms", "all_ready_ms")], num(s["front"]["p95_ms"]), num(s["back"]["p95_ms"])]) + " |")
    lines += ["", "数值为各试次的中位数；最小/最大、分阶段FPS、每帧原始记录、阶段CPU/分配/模型上传均保留在JSON/CSV中。",
              "提前转身时，原眼前未完成会保留为空，不伪造0ms。背后已派发通知不代表已生成网格；转身会触发原版的可见区编译。",
              "直接修改客户端内存调色板，修改时间排除；不证明结构应用、网络分发、光照、Sodium/Iris或真实多人性能。",
              "阶段包含嵌套和并行；不可把各阶段相加。提交字节不是显存净增长；驱动调用不是GPU执行时间。"]
    (root / "REPORT.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("Mixed report:", str(root / "REPORT.md"))


def selftest():
    class Tests(unittest.TestCase):
        def rows(self):
            rows = []
            def row(mode, scenario, warmup):
                budget, bg = {"NEAR16": (16,16), "VISIBLE16": (16,16), "VISIBLE4": (16,4), "LOW4": (4,4)}[mode]
                stats = dict(samples=5, fps=100, p95_ms=10, max_ms=12)
                return dict(trial=len(rows), mode=mode, scenario=scenario, warmup=warmup, budget=budget, background=bg,
                            targets=512, front_visible=256, dispatched=512, first_front_ms=30, front_ready_ms=100,
                            queue_drained_ms=200, turn_ms=200, back_ready_after_turn_ms=20, back_ready_before_turn=0,
                            return_ready_ms=2, all_ready_ms=222, dispatch_wall_ms=2, scan_mean_ms=.01, scan_max_ms=.04,
                            pre=stats, front=stats, back=stats, frames=stats, **{"return": stats})
            for mode in MODES: rows.append(row(mode,"INTERLEAVED",True))
            for scenario in SCENARIOS:
                for mode in MODES: rows.append(row(mode,scenario,False))
            return rows
        def test_complete(self):
            rows=self.rows();validate(rows,1);self.assertEqual(len(summarize(rows)),12)
        def test_incomplete_rejected(self):
            with self.assertRaises(ValueError):validate(self.rows()[:-1],1)
        def test_bad_dispatch(self):
            rows=self.rows();rows[5]["dispatched"]=511
            with self.assertRaises(ValueError):validate(rows,1)
        def test_missing_front(self):
            rows=self.rows();rows[5]["front_ready_ms"]=None
            with self.assertRaises(ValueError):validate(rows,1)
        def test_early_unfinished_not_zero(self):
            rows=self.rows();rows[-1]["front_ready_ms"]=None;validate(rows,1)
            self.assertIsNone(summarize(rows)[-1]["front_ready_ms"]["median"])
    result=unittest.TextTestRunner().run(unittest.defaultTestLoader.loadTestsFromTestCase(Tests))
    return 0 if result.wasSuccessful() else 1


if __name__ == "__main__":
    if sys.argv[1:]==["selftest"]:sys.exit(selftest())
    parser=argparse.ArgumentParser();parser.add_argument("directory",type=Path);parser.add_argument("--repeats",type=int,default=3)
    args=parser.parse_args();report(args.directory,args.repeats)
