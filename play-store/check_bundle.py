"""Verify actual bundled native LOAD alignments and assets."""
import pathlib
import subprocess
import sys
import tempfile
import zipfile

bundle = pathlib.Path(sys.argv[1])
with zipfile.ZipFile(bundle) as z, tempfile.TemporaryDirectory() as tmp:
    names = [name for name in z.namelist() if name.startswith("base/lib/") and name.endswith(".so")]
    assert names, "MapLibre native libraries missing"
    for required in ("base/assets/osm-index.bin", "base/assets/postal-areas.bin", "base/assets/geodata-attribution.txt"):
        assert required in z.namelist(), required
    failures = []
    for name in names:
        local = pathlib.Path(tmp) / "lib.so"
        local.write_bytes(z.read(name))
        output = subprocess.check_output(["readelf", "-lW", str(local)], text=True)
        alignments = [int(line.split()[-1], 16) for line in output.splitlines() if line.strip().startswith("LOAD ")]
        assert alignments, f"No LOAD headers: {name}"
        print(name, "min alignment:", hex(min(alignments)))
        if min(alignments) < 0x4000:
            failures.append(name)
    if failures:
        raise SystemExit("Native 16 KiB alignment incompatible: " + ", ".join(failures))
print("Embedded ELF alignments >= 16 KiB; runtime testing remains required.")
