import sys
from pathlib import Path, PurePosixPath
from zipfile import ZipFile

base_jar, classes, preview_jar = map(Path, sys.argv[1:])
model_path = "ish/oncourse/server/api/v1/model"
enum_class = f"{model_path}/PreferenceEnumDTO.class"


def is_preference_class(name):
    path = PurePosixPath(name)
    return str(path.parent) == model_path and path.suffix == ".class" and (
        name == enum_class or path.name.startswith("PreferenceEnumDTO$")
    )


replacements = {path.relative_to(classes).as_posix(): path for path in classes.rglob("*.class")}
assert enum_class in replacements and all(map(is_preference_class, replacements))

with ZipFile(base_jar) as original, ZipFile(preview_jar, "w") as preview:
    names = original.namelist()
    assert len(names) == len(set(names)), "The release API JAR contains duplicate entries"
    assert set(filter(is_preference_class, names)) == set(replacements)
    assert not any(
        name.startswith("META-INF/") and name.upper().endswith((".SF", ".RSA", ".DSA", ".EC"))
        for name in names
    ), "Cannot replace classes in a signed API JAR"
    preview.comment = original.comment
    for entry in original.infolist():
        replacement = replacements.get(entry.filename)
        preview.writestr(entry, replacement.read_bytes() if replacement else original.read(entry))
