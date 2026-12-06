#!/usr/bin/env python3
"""Read-only static audit for the Arohi AI repository."""
from html.parser import HTMLParser
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
HTML = ROOT / "index.html"
errors = []
warnings = []

class DocumentAudit(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.ids = set()
        self.inline_scripts = []
        self.current_script = []
        self.in_script = False

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        element_id = attrs.get("id")
        if element_id:
            if element_id in self.ids:
                errors.append(f"Duplicate HTML id: {element_id}")
            self.ids.add(element_id)
        if tag == "script":
            self.in_script = True
            self.current_script = []

    def handle_data(self, data):
        if self.in_script:
            self.current_script.append(data)

    def handle_endtag(self, tag):
        if tag == "script" and self.in_script:
            self.inline_scripts.append("".join(self.current_script))
            self.current_script = []
            self.in_script = False

def main():
    parser = DocumentAudit()
    if not HTML.exists():
        errors.append("index.html is missing")
    else:
        source = HTML.read_text(encoding="utf-8")
        try:
            parser.feed(source)
            parser.close()
        except Exception as exc:
            errors.append(f"HTML parser error: {exc}")

        required_ids = {"btn", "stop", "typed", "send", "status", "heard", "gear", "theme"}
        missing = sorted(required_ids - parser.ids)
        if missing:
            errors.append("Required UI elements missing: " + ", ".join(missing))
        if "<!DOCTYPE HTML>" not in source[:100].upper():
            warnings.append("DOCTYPE declaration was not found near the start of index.html")

        for index, js in enumerate(parser.inline_scripts, start=1):
            if js.strip():
                (ROOT / f".arohi-inline-script-{index}.js").write_text(js, encoding="utf-8")

    print("Arohi AI repository audit")
    print("=========================")
    print(f"HTML file: {'found' if HTML.exists() else 'missing'}")
    print(f"Unique HTML IDs: {len(parser.ids)}")
    print(f"Inline scripts extracted: {len(parser.inline_scripts)}")
    for item in warnings:
        print(f"WARNING: {item}")
    for item in errors:
        print(f"ERROR: {item}")
    return 1 if errors else 0

if __name__ == "__main__":
    sys.exit(main())
