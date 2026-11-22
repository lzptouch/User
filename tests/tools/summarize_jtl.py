#!/usr/bin/env python3
"""解析 JMeter jtl（CSV）输出 avg/P95/P99/吞吐/错误率的 markdown 表。
用法: python3 tests/tools/summarize_jtl.py report/*.jtl > docs/raw/perf-summary.md
"""
import csv
import glob
import os
import sys


def percentile(sorted_vals, p):
    if not sorted_vals:
        return 0
    k = (len(sorted_vals) - 1) * p
    f = int(k)
    c = min(f + 1, len(sorted_vals) - 1)
    return int(sorted_vals[f] + (sorted_vals[c] - sorted_vals[f]) * (k - f))


def summarize(path):
    elapsed = []
    errors = 0
    first_ts = None
    last_ts = None
    with open(path, newline="") as f:
        reader = csv.DictReader(f)
        for row in reader:
            try:
                elapsed.append(int(row["elapsed"]))
                ts = int(row["timeStamp"])
                first_ts = ts if first_ts is None else min(first_ts, ts)
                last_ts = ts if last_ts is None else max(last_ts, ts)
                if row.get("responseCode") not in ("200", "OK") or row.get("success") == "false":
                    errors += 1
            except (KeyError, ValueError):
                continue
    elapsed.sort()
    n = len(elapsed)
    duration_s = max((last_ts - first_ts) / 1000.0, 0.001) if first_ts else 0
    return {
        "file": os.path.basename(path),
        "samples": n,
        "avg": int(sum(elapsed) / n) if n else 0,
        "p95": percentile(elapsed, 0.95),
        "p99": percentile(elapsed, 0.99),
        "tps": round(n / duration_s, 1) if duration_s else 0,
        "err": round(errors / n * 100, 2) if n else 0,
    }


def main():
    files = []
    for pattern in sys.argv[1:]:
        files.extend(glob.glob(pattern))
    if not files:
        print("用法: python3 tests/tools/summarize_jtl.py report/*.jtl", file=sys.stderr)
        sys.exit(1)
    rows = [summarize(p) for p in sorted(files)]
    print("| 文件 | 样本数 | 平均(ms) | P95(ms) | P99(ms) | TPS | 错误率(%) |")
    print("| --- | --- | --- | --- | --- | --- | --- |")
    for r in rows:
        print(f"| {r['file']} | {r['samples']} | {r['avg']} | {r['p95']} | {r['p99']} | {r['tps']} | {r['err']} |")


if __name__ == "__main__":
    main()
