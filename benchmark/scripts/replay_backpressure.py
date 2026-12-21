"""Discrete-event sensitivity test. No camera frames or model inference are replayed."""
import argparse
import csv
import json
import re
from collections import deque
from math import ceil
from pathlib import Path
from statistics import mean


def stats(values):
    ordered = sorted(values)
    return dict(mean=mean(values), p50=ordered[ceil(.50 * len(values)) - 1],
                p95=ordered[ceil(.95 * len(values)) - 1])


def replay(count, window_ns, costs, drop_busy):
    pending = deque()
    waits, responses = [], []
    peak = completed = 0
    for index in range(count):
        arrival = index * window_ns // count
        while pending and pending[0] <= arrival:
            pending.popleft()
        if pending and drop_busy:
            continue
        start = pending[-1] if pending else arrival
        finish = start + costs[len(waits) % len(costs)]
        pending.append(finish)
        peak = max(peak, len(pending) - 1)
        completed += finish <= window_ns
        waits.append((start - arrival) / 1e6)
        responses.append((finish - arrival) / 1e6)
    return dict(arrivals=count, accepted=len(waits), dropped=count-len(waits),
                drop_percent=100*(count-len(waits))/count, peak_waiting=peak,
                completed_in_window=completed, fps=completed*1e9/window_ns,
                drain_ms=max(0, pending[-1]-window_ns)/1e6,
                wait_ms=stats(waits), response_ms=stats(responses))


def read_run(path, seconds):
    with path.open(encoding='utf-8-sig') as stream:
        total, = csv.DictReader(stream)
    with path.with_name(path.name.removesuffix('.totals.csv')+'.csv').open(encoding='utf-8-sig') as stream:
        frames = list(csv.DictReader(stream))
    count = int(total['camera_callbacks'])
    config = {key: total[key] for key in (
        'device_model', 'android_api', 'backend_mode', 'ort_threads', 'model_version',
        'ort_runtime_version', 'input_resolution', 'camera_backpressure', 'semaphore_permits',
        'profile', 'scenario_id')}
    costs = [int(f['finished_ns'])-int(f['accepted_ns']) for f in frames]
    if (total['capture_kind'] != 'timed' or not costs or min(costs) <= 0
            or int(total['submitted_frames']) != len(costs)
            or int(total['successful_frames']) != len(costs)
            or count != len(costs) + int(total['dropped_frames'])
            or any(f['run_id'] != total['run_id'] or f['frame_outcome'] != 'READY'
                   or any(f[k] != v for k, v in config.items()) for f in frames)
            or not total['ort_runtime_version']
            or not re.fullmatch(r'[0-9a-f]{64}(/[0-9a-f]{64}){2}', total['model_version'])):
        raise ValueError(f'Incomplete or inconsistent baseline: {path}')
    return dict(run_id=total['run_id'], config=config, samples=len(costs),
                **{name: replay(count, seconds*10**9, costs, drop)
                   for name, drop in [('fifo', False), ('drop_busy', True)]})


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('folder', type=Path)
    parser.add_argument('--seconds', type=int, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.seconds <= 0:
        parser.error('Duration must be positive')
    runs = [read_run(p, args.seconds) for p in sorted(args.folder.glob('*.totals.csv'))]
    if (not runs or len({r['run_id'] for r in runs}) != len(runs)
            or any(r['config'] != runs[0]['config'] for r in runs)):
        parser.error('Need positive duration and distinct runs of a single configuration')
    report = dict(method='Uniform arrivals, cyclic observed service times, one worker, full drain',
                  seconds=args.seconds, runs=runs)
    args.output.write_text(json.dumps(report, indent=2), encoding='utf-8')
    for r in runs:
        for key in ('fifo', 'drop_busy'):
            print(r['run_id'][:8], key, r[key])
