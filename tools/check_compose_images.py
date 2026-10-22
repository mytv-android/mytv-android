"""Check production Kotlin for Coil image subcomposition, without building Android.

Run: python -I tools/check_compose_images.py
Prefer AsyncImage for its constraint-aware sizing. A deliberate exception should
be reviewed for visual equivalence and measured before changing this policy.
"""
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
# Strip Kotlin comments and literals before scanning identifiers. An aliased
# import still contains the original identifier and is therefore checked.
NON_CODE = re.compile(
    r'/\*.*?\*/|//[^\n]*|""".*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
    re.DOTALL,
)
SUBCOMPOSE_IMAGE = re.compile(r'\bSubcomposeAsyncImage(?:Content)?\b')


def main():
    paths = subprocess.check_output(
        ['git', 'ls-files', '--cached', '--others', '--exclude-standard', '-z', '--', '*.kt'],
        cwd=ROOT,
    ).decode('utf-8').split('\0')
    failures = []
    checked = 0
    for relative in paths:
        if not relative.startswith(('tv/', 'core/', 'webview/')) or '/src/main/' not in relative:
            continue
        checked += 1
        text = (ROOT / relative).read_text(encoding='utf-8')
        code = NON_CODE.sub(lambda match: '\n' * match.group().count('\n'), text)
        for match in SUBCOMPOSE_IMAGE.finditer(code):
            line = code.count('\n', 0, match.start()) + 1
            failures.append(f'{relative}:{line}: {match.group()}')
    if not checked:
        raise SystemExit('No production Kotlin files found.')
    if failures:
        raise SystemExit('\n'.join(failures))
    print(f'PASS: {checked} production Kotlin files checked; no Coil image subcomposition.')


if __name__ == '__main__':
    main()
