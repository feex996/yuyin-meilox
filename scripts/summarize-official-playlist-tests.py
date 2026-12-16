#!/usr/bin/env python3
"""Summarize real JUnit XML and report whether project reference values were available."""
import pathlib
import subprocess
import xml.etree.ElementTree as ET

root = pathlib.Path(__file__).resolve().parents[1]
result = subprocess.run(['rg', '--files', '-uuu', 'app/build/test-results/testDebugUnitTest', '-g', 'TEST-*.xml'],
                        cwd=root, text=True, capture_output=True)
if result.returncode not in (0, 1):
    raise SystemExit(result.stderr)
paths = result.stdout.splitlines()
if not paths:
    raise SystemExit('No JUnit XML results: tests cannot be claimed as passed.')
totals = dict(tests=0, failures=0, errors=0, skipped=0)
for name in sorted(paths):
    suite = ET.parse(root / name).getroot()
    counts = {key: int(suite.get(key, 0)) for key in totals}
    for key, value in counts.items():
        totals[key] += value
    print(suite.get('name'), ' '.join(f'{key}={value}' for key, value in counts.items()))
print('TOTAL', ' '.join(f'{key}={value}' for key, value in totals.items()))
reference = root / 'test/reference_values.txt'
if reference.is_file():
    print('Reference values file present; manual comparison is required before declaring delivery verified.')
    raise SystemExit('Unexpected reference values: review test/reference_values.txt explicitly.')
else:
    print('REFERENCE: test/reference_values.txt missing from repository. Reference comparison unavailable; no match/mismatch conclusion claimed.')
if totals['failures'] or totals['errors']:
    raise SystemExit('JUnit failures or errors detected.')
