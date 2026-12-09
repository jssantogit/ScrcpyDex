#!/usr/bin/env python3
"""Fail CI if the alpha APK does not contain both exact server assets."""
import hashlib
import pathlib
import sys
import zipfile

apk, helper, report = map(pathlib.Path, sys.argv[1:])
expected = {
    "assets/scrcpy-server-v5.0.1": (733930, "764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536"),
    "assets/scrcpydex-server.jar": (helper.stat().st_size, hashlib.sha256(helper.read_bytes()).hexdigest()),
}
lines = [f"apk={apk.name}", f"apk_sha256={hashlib.sha256(apk.read_bytes()).hexdigest()}", f"apk_bytes={apk.stat().st_size}"]
root = pathlib.Path(__file__).resolve().parents[2]
for name, source in {
    "assets/brand/app_transparent.png": root / "assets/app_transparent.png",
    "assets/devices/s23.png": root / "src/ScrcpyDex.App/Assets/Devices/s23.png",
}.items():
    expected[name] = (source.stat().st_size, hashlib.sha256(source.read_bytes()).hexdigest())
with zipfile.ZipFile(apk) as archive:
    names = archive.namelist()
    assert names.count("AndroidManifest.xml") == 1 and "classes.dex" in names, "Invalid APK"
    for name, (size, digest) in expected.items():
        assert names.count(name) == 1, f"Missing or duplicate {name}"
        assert archive.getinfo(name).file_size == size, f"Invalid size: {name}"
        assert hashlib.sha256(archive.read(name)).hexdigest() == digest, f"Invalid hash: {name}"
        lines.append(f"{name}\t{size}\t{digest}")
    lines.append("native_abis=" + ",".join(sorted({name.split("/")[1] for name in names if name.startswith("lib/") and name.endswith(".so")})))
report.parent.mkdir(parents=True, exist_ok=True)
report.write_text("\n".join(lines) + "\n", encoding="utf-8")
print(report.read_text(encoding="utf-8"))
