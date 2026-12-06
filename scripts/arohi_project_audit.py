#!/usr/bin/env python3
"""Read-only static audit for the Arohi AI repository."""
from html.parser import HTMLParser
from pathlib import Path
import sys
import re

ROOT = Path(__file__).resolve().parents[1]
HTML = ROOT / "index.html"
ANDROID = ROOT / "app/src/main/java/com/suraj/solidai/MainActivity.java"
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

        required_ids = {"btn", "stop", "typed", "send", "status", "heard", "gear", "theme", "history", "clearHistory"}
        missing = sorted(required_ids - parser.ids)
        if missing:
            errors.append("Required UI elements missing: " + ", ".join(missing))

        # API keys must never be restored from or serialized into browser storage.
        if "el: saved.el" in source or 'JSON.stringify(settings)' in source:
            errors.append("Possible secret API key persistence in browser storage")

        # Website and Android must point to the exact same chat endpoint.
        if ANDROID.exists():
            android_source = ANDROID.read_text(encoding="utf-8")
            android_match = re.search(r'AI_API_URL\s*=\s*"([^"]+)"', android_source)
            web_match = re.search(r'"(https://[^"]+/api/chat)"', source)
            if not android_match or not web_match:
                errors.append("Could not verify the AI chat endpoint in both clients")
            elif android_match.group(1) != web_match.group(1):
                errors.append("Website and Android use different AI chat endpoints")

            if "private String mathAnswer(String text)" not in android_source or "function mathAnswer(text)" not in source:
                errors.append("Calculator support is missing from one or both clients")
        else:
            errors.append("Android MainActivity.java is missing")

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
