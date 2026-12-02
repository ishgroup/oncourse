import os
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

base_jar, assets, preview_jar = map(Path, sys.argv[1:])
build_id = os.environ["PREVIEW_BUILD_ID"]
client_script = f"client.{build_id}.js"
vendor_script = f"vendors.{build_id}.js"
index = (assets / "index.html").read_text()
assert client_script in index and (assets / client_script).is_file()
assert vendor_script in index and (assets / vendor_script).is_file()

replacements = {
    f"static/{path.relative_to(assets).as_posix()}": path
    for path in assets.rglob("*")
    if path.is_file()
}

with ZipFile(base_jar) as original, ZipFile(preview_jar, "w", ZIP_DEFLATED) as preview:
    assert {"static/index.html", "static/client.124.2.2.js"} <= set(original.namelist())
    assert not any(
        name.startswith("META-INF/") and name.upper().endswith((".SF", ".RSA", ".DSA", ".EC"))
        for name in original.namelist()
    ), "Cannot overlay assets in a signed server JAR"
    for entry in original.infolist():
        raw_name = entry.filename.removesuffix(".gz")
        if entry.filename not in replacements and raw_name not in replacements:
            preview.writestr(entry, original.read(entry))
    for name, path in replacements.items():
        preview.write(path, name)
