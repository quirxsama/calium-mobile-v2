"""Create a portable x64 Windows preview with its WebView2 loader and notices."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import os
import zipfile

ROOT = Path(__file__).resolve().parent
LOADER_SHA256 = "86545b66cdb0603bc26b626fb9ad610cb6e71f28d468f5ea66df23b03dda96d5"


def cargo(*args):
    return subprocess.check_output(["cargo", *args], cwd=ROOT)


def dependency_notices(packages):
    files = {}
    notices = []
    for package in sorted(packages, key=lambda p: p["name"]):
        if not package["source"]:
            continue
        name = package["name"] + "-" + package["version"]
        notices.append(f"{name}  {package['license']}  {package['repository'] or ''}")
        base = Path(package["manifest_path"]).parent
        for file in base.iterdir():
            if file.is_file() and file.name.upper().startswith(("LICENSE", "COPYING", "NOTICE")):
                files[f"licenses/{name}/{file.name}"] = file.read_bytes()
    files["licenses/dependencies.txt"] = ("\n".join(notices) + "\n").encode()
    return files


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--target", choices=["x86_64-pc-windows-msvc", "x86_64-pc-windows-gnu"],
                        default="x86_64-pc-windows-msvc")
    parser.add_argument("--out", type=Path, default=ROOT / "target" / "packages")
    parser.add_argument("--installer", action="store_true", help="Also build per-user NSIS setup")
    parser.add_argument("--linux-notices", type=Path, help="Only collect Linux dependency notices")
    args = parser.parse_args()
    if args.linux_notices:
        meta = json.loads(cargo("metadata", "--format-version", "1", "--locked",
                                "--filter-platform", "x86_64-unknown-linux-gnu"))
        for name, content in dependency_notices(meta["packages"]).items():
            path = args.linux_notices / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(content)
        return
    cargo("build", "--locked", "--release", "--target", args.target)
    meta = json.loads(cargo("metadata", "--format-version", "1", "--locked", "--filter-platform", args.target))
    packages = meta["packages"]
    version = next(p["version"] for p in packages if p["name"] == "calium-pc")
    binary = Path(meta["target_directory"]) / args.target / "release" / "calium-pc.exe"
    files = {"Calium.exe": binary.read_bytes()}
    if b"webview2loader.dll\0" in files["Calium.exe"].lower():
        bindings = next(p for p in packages if p["name"] == "webview2-com-sys")
        loader = Path(bindings["manifest_path"]).parent / "x64" / "WebView2Loader.dll"
        files[loader.name] = loader.read_bytes()
        if hashlib.sha256(files[loader.name]).hexdigest() != LOADER_SHA256:
            raise ValueError("Check the WebView2 SDK version and update notices before redistribution")
    for name in ["LICENSE", "NOTICE"]:
        files[name + ".txt"] = (ROOT.parent / name).read_bytes()
    for item in (ROOT / "licenses").glob("*.txt"):
        files["licenses/" + item.name] = item.read_bytes()
    files["README.txt"] = (ROOT / "README.md").read_bytes()
    files.update(dependency_notices(packages))
    files["SHA256SUMS.txt"] = "".join(
        hashlib.sha256(content).hexdigest() + "  " + name + "\n"
        for name, content in sorted(files.items())
    ).encode()
    args.out.mkdir(parents=True, exist_ok=True)
    path = args.out / f"Calium-PC-{version}-windows-x64.zip"
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for name, content in sorted(files.items()):
            archive.writestr("Calium-PC/" + name, content)
    print(hashlib.sha256(path.read_bytes()).hexdigest(), path)
    if args.installer:
        setup = path.with_suffix(".exe").resolve()
        with tempfile.TemporaryDirectory() as temp:
            with zipfile.ZipFile(path) as archive:
                archive.extractall(temp)
            cleanup = Path(temp) / "cleanup.nsh"
            source = Path(temp) / "Calium-PC"
            with cleanup.open("w", encoding="utf-8") as commands:
                for item in sorted(source.rglob("*"), reverse=True):
                    op = "RMDir" if item.is_dir() else "Delete"
                    name = str(item.relative_to(source)).replace("/", "\\").replace("$", "$$")
                    print(f'{op} "$INSTDIR\\{name}"', file=commands)
            define = "/D" if os.name == "nt" else "-D"
            subprocess.run(["makensis", define + "VERSION=" + version,
                            define + "OUTPUT=" + str(setup), define + "SOURCE=" + str(source),
                            define + "CLEANUP=" + str(cleanup), "installer.nsi"], cwd=ROOT, check=True)
        print(hashlib.sha256(setup.read_bytes()).hexdigest(), setup)


if __name__ == "__main__":
    main()
