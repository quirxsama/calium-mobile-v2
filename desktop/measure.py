"""Sample an existing Calium process tree. Install psutil in the developer environment."""
import argparse
import csv
import sys
import time

import psutil


def snapshot(root):
    """Use creation time as well as PID so a recycled process never inherits CPU time."""
    if not root.is_running():
        return {}
    rows = {}
    for proc in [root, *root.children(recursive=True)]:
        try:
            with proc.oneshot():
                times = proc.cpu_times()
                memory = proc.memory_info()
                rows[(proc.pid, proc.create_time())] = (times.user + times.system, memory.rss)
        except psutil.NoSuchProcess:
            continue
    return rows


def sample(root, seconds, output):
    cpu_count = psutil.cpu_count() or 1
    previous = snapshot(root)
    if not previous:
        raise SystemExit("Process is no longer running")
    writer = csv.writer(output)
    writer.writerow(["elapsed_s", "processes", "machine_cpu_percent", "sum_rss_mib"])
    start = last = time.monotonic()
    for tick in range(1, seconds + 1):
        time.sleep(max(0, start + tick - time.monotonic()))
        current = snapshot(root)
        if not current:
            break
        now = time.monotonic()
        cpu = sum(max(0, usage - previous.get(key, (0, 0))[0])
                  for key, (usage, _) in current.items())
        memory = sum(rss for _, rss in current.values())
        writer.writerow([round(now - start, 3), len(current),
                         round(100 * cpu / (now - last) / cpu_count, 2),
                         round(memory / 2**20, 2)])
        output.flush()
        previous, last = current, now


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pid", type=int, help="PID of Calium.exe")
    parser.add_argument("--seconds", type=int, default=600)
    options = parser.parse_args()
    if options.seconds < 1 or options.pid < 1:
        parser.error("PID and duration must be positive")
    try:
        sample(psutil.Process(options.pid), options.seconds, sys.stdout)
    except psutil.NoSuchProcess:
        sys.exit("Process is no longer running")
    except psutil.AccessDenied:
        sys.exit("Cannot read the selected process tree")
