"""Sample an existing Calium process tree. Install psutil in the developer environment."""
import argparse
import csv
import subprocess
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


def nvidia_utilization(gpu):
    """An unavailable device is an empty field, never an invented zero."""
    try:
        result = subprocess.run(
            ["nvidia-smi", f"--id={gpu}", "--query-gpu=utilization.gpu",
             "--format=csv,noheader,nounits"],
            capture_output=True, timeout=0.75, check=True, text=True,
        )
        percent = int(result.stdout.strip())
        return percent if 0 <= percent <= 100 else None
    except (OSError, ValueError, subprocess.SubprocessError):
        return None


def sample(root, seconds, output, gpu=None):
    cpu_count = psutil.cpu_count() or 1
    previous = snapshot(root)
    if not previous:
        raise SystemExit("Process is no longer running")
    writer = csv.writer(output)
    header = ["elapsed_s", "processes", "machine_cpu_percent", "sum_rss_mib"]
    if gpu is not None:
        header.append(f"machine_nvidia_{gpu}_percent")
    writer.writerow(header)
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
        row = [round(now - start, 3), len(current),
               round(100 * cpu / (now - last) / cpu_count, 2),
               round(memory / 2**20, 2)]
        if gpu is not None:
            row.append(nvidia_utilization(gpu))
        writer.writerow(row)
        output.flush()
        previous, last = current, now


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pid", type=int, help="PID of calium-pc or Calium.exe")
    parser.add_argument("--seconds", type=int, default=600)
    parser.add_argument("--nvidia", type=int, metavar="INDEX",
                        help="Whole-device GPU utilization from nvidia-smi, including unrelated apps")
    options = parser.parse_args()
    if options.nvidia is not None and options.nvidia < 0:
        parser.error("GPU index must be non-negative")
    if options.seconds < 1 or options.pid < 1:
        parser.error("PID and duration must be positive")
    try:
        sample(psutil.Process(options.pid), options.seconds, sys.stdout, options.nvidia)
    except psutil.NoSuchProcess:
        sys.exit("Process is no longer running")
    except psutil.AccessDenied:
        sys.exit("Cannot read the selected process tree")
