#!/usr/bin/env python3
"""Cahier des charges 11.1 : la CI échoue si une exigence Must n'a ni test ni case de recette."""
import csv
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
TEST_DIRS = re.compile(r"(commonTest|androidInstrumentedTest|_tests|supabase/tests)/")


def check(rows, sources, recette):
    errors, numbers = [], {}
    for row in rows:
        rid, tests = row["id"], [t for t in row["tests automatisés"].split(" | ") if t]
        family, number = rid.rsplit("-", 1)
        numbers.setdefault(family, []).append(int(number))
        for name in tests:
            if name not in sources:
                errors.append(f"{rid} : test introuvable « {name} »")
        if row["recette"] and f"- [ ] {row['recette']} " not in recette:
            errors.append(f"{rid} : case absente de RECETTE.md")
        if "Must" in row["priorité"]:
            if not tests and not row["recette"]:
                errors.append(f"{rid} : Must sans test ni recette")
    # Une ligne supprimée laisse un trou dans la numérotation.
    for family, seen in numbers.items():
        for n in sorted(set(range(1, max(seen) + 1)) - set(seen)):
            errors.append(f"{family}-{n:02d} : absente du fichier")
    return errors


def main():
    files = [p for p in ROOT.rglob("*") if p.suffix in {".kt", ".ts", ".sql"} and TEST_DIRS.search(p.as_posix())]
    # Le nom d'un fichier SQL compte comme un test ; les apostrophes TypeScript sont désechappées.
    sources = "\n".join(p.name + "\n" + p.read_text(encoding="utf-8").replace("\\'", "'") for p in files)
    with open(ROOT / "docs/traceability.csv", encoding="utf-8", newline="") as f:
        rows = list(csv.DictReader(f, delimiter=";"))
    errors = check(rows, sources, (ROOT / "docs/RECETTE.md").read_text(encoding="utf-8"))
    print("\n".join(errors) or f"Traçabilité : {len(rows)} exigences vérifiées.")
    return 1 if errors else 0


if __name__ == "__main__":
    # Autotest : chaque règle doit se déclencher.
    bad = [{"id": "F-AAA-02", "priorité": "Must", "tests automatisés": "", "recette": ""},
           {"id": "F-AAA-03", "priorité": "Should", "tests automatisés": "nope", "recette": "F-AAA-03"}]
    assert len(check(bad, "", "")) == 4, check(bad, "", "")
    sys.exit(main())
