#!/usr/bin/env python3
"""The web gate runs its checks as parallel jobs (.github/workflows/web.yml) instead of one `pnpm check`. This makes sure that split can
never silently drop a check: every `pnpm <script>` in web/package.json's "check" script must also be run by web.yml.

    python3 .github/scripts/check-web-ci-coverage.py
"""
import json
import pathlib
import re
import sys

root = pathlib.Path(__file__).resolve().parents[2]
check = json.loads((root / "web" / "package.json").read_text())["scripts"]["check"]
wanted = re.findall(r"pnpm\s+([A-Za-z0-9:_-]+)", check)
workflow = (root / ".github" / "workflows" / "web.yml").read_text()
ran = set(re.findall(r"^\s*(?:-\s*)?run:\s*pnpm\s+(?:run\s+)?([A-Za-z0-9:_-]+)", workflow, flags=re.M))
ran |= set(re.findall(r"^\s+pnpm\s+(?:run\s+)?([A-Za-z0-9:_-]+)", workflow, flags=re.M))

missing = [name for name in wanted if name not in ran]
if missing:
    print("web.yml does not run these checks of `pnpm check`: " + ", ".join(missing), file=sys.stderr)
    print("Add them to a job in .github/workflows/web.yml (or remove them from the check script on purpose).", file=sys.stderr)
    sys.exit(1)
print(f"web.yml runs every check of `pnpm check` ({len(wanted)}): {', '.join(wanted)}")
