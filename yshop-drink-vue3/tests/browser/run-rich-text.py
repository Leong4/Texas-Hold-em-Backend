from functools import partial
from html.parser import HTMLParser
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import json
import os
import re
import subprocess
import sys
import tempfile
import threading

class QuietHandler(SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass

class Result(HTMLParser):
    def __init__(self):
        super().__init__()
        self.in_result = False
        self.result = ''
        self.attributes = {}
    def handle_starttag(self, tag, attrs):
        attributes = dict(attrs)
        if tag == 'pre' and attributes.get('id') == 'result':
            self.attributes = attributes
            self.in_result = True
    def handle_endtag(self, tag):
        if tag == 'pre':
            self.in_result = False
    def handle_data(self, data):
        if self.in_result:
            self.result += data

root = Path.cwd()
chrome = os.environ.get('RIVER_CHROME_BIN', '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome')
with ThreadingHTTPServer(('127.0.0.1', 0), partial(QuietHandler, directory=str(root / '.rich-text-fixture-dist'))) as server, tempfile.TemporaryDirectory(prefix='river-editor-chrome-') as profile:
    worker = threading.Thread(target=server.serve_forever, daemon=True)
    worker.start()
    flags = ['--headless', '--disable-background-networking', '--disable-component-update',
             '--disable-sync', '--no-first-run', '--use-mock-keychain', '--password-store=basic',
             '--proxy-server=http://127.0.0.1:9', '--proxy-bypass-list=127.0.0.1',
             '--enable-logging=stderr', '--virtual-time-budget=12000',
             '--user-data-dir=' + profile, '--dump-dom']
    try:
        child = subprocess.run([chrome, *flags,
                                f'http://127.0.0.1:{server.server_port}/tests/browser/rich-text.html'],
                               capture_output=True, timeout=35,
                               env={'HOME': profile, 'PATH': '/usr/bin:/bin:/usr/sbin:/sbin', 'LANG': 'en_US.UTF-8'})
    finally:
        server.shutdown()
        worker.join()
parser = Result()
parser.feed(child.stdout.decode(errors='replace'))
output = {
    'exit': child.returncode,
    'finished': parser.attributes.get('data-finished') == 'true',
    'checks': json.loads(parser.result) if parser.result else {},
    'fixture_errors': {k: v for k, v in parser.attributes.items() if k.endswith('-error')},
    'browser_exception_types': re.findall(r'\b(?:TypeError|ReferenceError|SyntaxError)\b', '\n'.join(
        line for line in child.stderr.decode(errors='replace').splitlines() if 'CONSOLE' in line)),
    'resolved_editor_modules': json.loads((root / '.rich-text-editor-modules.json').read_text())
}
print(json.dumps(output, indent=2))
if (
    output['exit'] != 0 or not output['finished'] or output['fixture_errors']
    or output['browser_exception_types'] or len(output['checks']) != 21
    or not all(output['checks'].values())
):
    sys.exit(1)
