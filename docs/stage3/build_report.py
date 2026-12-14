"""Builds docs/stage3/stage3-report.pdf from stage3-report.md + case-analyses.md + evidence screenshots.
Run from the repo root: python3 docs/stage3/build_report.py   (needs pandoc and Python playwright with Chromium)."""
import pathlib, re, subprocess, sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
D = ROOT / "docs/stage3"
SHOTS = ROOT / "evidence/kuma/screenshots"

report = (D / "stage3-report.md").read_text()
cases = (D / "case-analyses.md").read_text()
cases = cases[cases.index("## Case 01"):]


def add_shots(block: str) -> str:
    def repl(m):
        n = m.group(1)
        out = [m.group(0), ""]
        for kind, label in (("terminal", "docker run output"), ("judge", "Judge report")):
            f = SHOTS / f"case{n}-{kind}.png"
            if f.exists():
                out.append(f'<figure><img src="{f.as_uri()}"><figcaption>Case {n}: {label} '
                           f'(<code>evidence/kuma/screenshots/case{n}-{kind}.png</code>)</figcaption></figure>')
            else:
                out.append(f'<p class="missing">Screenshot to add: case{n}-{kind}.png</p>')
        return "\n".join(out) + "\n"
    return re.sub(r"- \*\*Screenshots:\*\*.*?case(\d\d)-terminal\.png.*\n", repl, block)


# the per-case screenshot line names the case number in the first file only for 01; normalise it
cases = re.sub(r"- \*\*Screenshots:\*\* `evidence/kuma/screenshots/case(\d\d)-terminal\.png`, `case\d\d-judge\.png`",
               r"- **Screenshots:** `case\1-terminal.png`, `case\1-judge.png`", cases)
cases = add_shots(cases)
report = report.replace("{{CASES}}", "## Case analyses\n\nEach Case follows the same template: run ID, BRs, scenario, inputs, fit, expected, actual (with trace evidence), Judge, our judgement, agreement or missing evidence, follow-up, screenshots. The same text is in `docs/stage3/case-analyses.md`.\n\n" + cases.replace("\n## Summary of what the 10 Cases found", "\n## Summary of what the 10 Cases found"))

retest = ROOT / "evidence/kuma/retest"
def first_answer(tag):
    t = (retest / tag / "case03.txt").read_text()
    a = t.split("-----", 2)[2].split("\n", 1)[1]
    return "\n".join(a.split("\n===== Input 2")[0].strip().splitlines()[:9])
shot = ("**Case 03, input 1. Before** (`evidence/kuma/retest/before/case03.txt`):\n\n```\n" + first_answer("before") +
        "\n```\n\n**After** (`evidence/kuma/retest/after/case03.txt`):\n\n```\n" + first_answer("after") + "\n```\n")
report = report.replace("{{RETEST_SHOT}}", shot)

css = """
@page { size: Letter; margin: 18mm 16mm; }
body { max-width: none !important; margin: 0 !important; padding: 0 !important; font-family: 'DejaVu Sans', Arial, sans-serif; font-size: 10pt; line-height: 1.45; color: #222; }
header h1.title { font-size: 22pt; margin: 0 0 2pt; color: #7a1f2b; }
header p.subtitle { font-size: 11pt; color: #555; margin: 0 0 12pt; }
h1 { font-size: 15pt; color: #7a1f2b; border-bottom: 1.5px solid #d9b8bd; padding-bottom: 3pt; margin-top: 18pt; page-break-after: avoid; }
h2 { font-size: 12pt; color: #333; margin-top: 14pt; page-break-after: avoid; }
table { border-collapse: collapse; width: 100%; margin: 6pt 0; font-size: 8.6pt; page-break-inside: auto; }
th, td { border: 1px solid #ccc; padding: 3pt 5pt; vertical-align: top; text-align: left; }
th { background: #f4ecec; }
tr { page-break-inside: avoid; }
code { font-family: 'DejaVu Sans Mono', monospace; font-size: 8.4pt; background: #f5f5f3; padding: 0 2px; }
pre { background: #f7f6f2; border: 1px solid #e3e0d8; padding: 6pt; font-size: 7.8pt; white-space: pre-wrap; page-break-inside: avoid; }
pre code { background: none; }
figure { margin: 6pt 0 10pt; page-break-inside: avoid; }
figure img { width: 100%; border: 1px solid #bbb; }
figcaption { font-size: 8pt; color: #555; margin-top: 2pt; }
p.missing { border: 1px dashed #c33; color: #c33; padding: 6pt; font-size: 9pt; }
hr { border: none; border-top: 1px solid #ddd; }
"""
tmp = D / "_report.md"
tmp.write_text(report)
html = subprocess.run(["pandoc", str(tmp), "-f", "markdown", "-t", "html5", "-s", "--metadata", "lang=en"],
                      capture_output=True, text=True, check=True).stdout
html = html.replace("</head>", f"<style>{css}</style></head>")
out_html = D / "_report.html"
out_html.write_text(html)
tmp.unlink()

from playwright.sync_api import sync_playwright
with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page()
    pg.goto(out_html.as_uri())
    pg.pdf(path=str(D / "stage3-report.pdf"), format="Letter", print_background=True,
           margin={"top": "16mm", "bottom": "16mm", "left": "14mm", "right": "14mm"},
           display_header_footer=True, header_template="<span></span>",
           footer_template='<div style="font-size:7pt;width:100%;text-align:center;color:#888">DetourTO · Stage 3 · <span class="pageNumber"></span>/<span class="totalPages"></span></div>')
    b.close()
out_html.unlink()
print("wrote", D / "stage3-report.pdf")
