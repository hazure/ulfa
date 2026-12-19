"""Read-only ULFA baseline inventory. Usage: python scripts/refactor_scan.py"""

import re
from collections import Counter
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1] / 'app/src/main'
MASK = re.compile(r'''//[^\n]*|/\*.*?\*/|""".*?"""|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*' ''', re.S | re.X)
IMPORT = re.compile(r'(?m)^import[ \t]+(\w+(?:\.\w+)*(?:\.\*)?)(?:[ \t]+as[ \t]+(\w+))?')
COMPOSE = re.compile(r'@Composable\s+(?:(?:private|internal|public|inline|override)\s+)*'
                     r'fun\s+(?:<[^>]+>\s+)?([\w.]+)\s*\(')
PRIVATE = re.compile(r'\bprivate\s+(?:(?:suspend|inline|const|data|lateinit|tailrec)\s+)*'
                     r'(?:fun|class|object|val|var)\s+(?:<[^>]+>\s+)?(?:\w+\.)*(\w+)')
STREAM = re.compile(r'\b(?:\w*(?:InputStream|OutputStream)|RandomAccessFile|ZipFile|'
                    r'bufferedReader|bufferedWriter|reader|writer)\s*\(|\.(?:inputStream|outputStream|errorStream)\b')


def blank(match):
    return re.sub(r'[^\n]', ' ', match[0])


def pairs(code):
    stack, ends = [], {}
    for i, char in enumerate(code):
        if char in '({':
            stack.append(i)
        elif char in ')}':
            start = stack.pop()
            if (code[start], char) not in [('(', ')'), ('{', '}')]:
                raise ValueError(f'unmatched delimiter at offset {i}')
            ends[start] = i
    if stack:
        raise ValueError(f'unclosed delimiter at offset {stack[-1]}')
    return ends


def scan(text, report):
    code = MASK.sub(blank, text)
    ends = pairs(code)

    def line(i):
        return code.count('\n', 0, i) + 1

    def after(i):
        while i < len(code) and code[i].isspace():
            i += 1
        return i

    for label, pattern in [('!!', r'!!'), ('GlobalScope', r'\bGlobalScope\b'),
                           ('thread', r'\b(?:Thread|thread)\s*[({]')]:
        for m in re.finditer(pattern, code):
            report(label, line(m.start()))

    for m in re.finditer(r'\bdata\s+class\s+(\w+)[^{(]*\(', code):
        end = ends[m.end() - 1]
        pos = after(end + 1)
        mutable = re.search(r'\bvar\b', code[m.end():end])
        if code[pos:pos + 1] == '{':
            body = code[pos + 1:ends[pos]]
            mutable = mutable or re.search(r'(?m)^\s*(?:(?:private|internal|public|override)\s+)*var\b', body)
        if mutable:
            report('mutable-data', line(m.start()), m[1])

    for m in COMPOSE.finditer(code):
        pos = after(ends[m.end() - 1] + 1)
        if code[pos:pos + 1] == ':':
            pos = re.search(r'[{=]', code[pos:]).start() + pos
        if code[pos:pos + 1] == '=':
            # Expression body: include calls and trailing lambdas on the same logical line.
            pos = after(pos + 1)
            while pos < len(code) and code[pos] != '\n':
                pos = ends.get(pos, pos) + 1
            end = pos
        else:
            end = ends[pos]
        first = line(m.start())
        if line(end) - first + 1 > 100:
            report('long-composable', first, f'{m[1]} through {line(end)} ({line(end)-first+1})')

    for m in re.finditer(r'\bwhen\s*[(\{]', code):
        pos = m.end() - 1
        if code[pos] == '(':
            pos = after(ends[pos] + 1)
        if code[pos:pos + 1] == '{':
            i, end = pos + 1, ends[pos]
            while i < end:
                if code.startswith('else', i) and re.match(r'else\s*->', code[i:]):
                    break
                i = ends.get(i, i) + 1
            else:
                report('when-no-else', line(m.start()))

    for n, row in enumerate(code.splitlines(), 1):
        stream = STREAM.search(row)
        if stream and not re.search(r'\.use(?:Lines)?\b', row[stream.end():]):
            report('stream-no-use', n, stream[0])

    words = Counter(re.findall(r'\w+', IMPORT.sub('', code)))
    for literal in MASK.finditer(text):
        if literal[0].startswith('"'):
            for template in re.finditer(r'\$(\w+|\{[^}]*\})', literal[0]):
                words.update(re.findall(r'\w+', template[1]))
    for m in IMPORT.finditer(code):
        name = m[2] or m[1].split('.')[-1]
        if name not in ('*', 'getValue', 'setValue') and not words[name]:
            report('unused-import', line(m.start()), name)
    for m in PRIVATE.finditer(code):
        if words[m[1]] == 1:
            report('private-once', line(m.start()), m[1])


def main():
    hits = {key: [] for key in ('!!', 'GlobalScope', 'mutable-data', 'long-composable',
                                'long-file', 'thread', 'stream-no-use', 'when-no-else',
                                'private-once', 'unused-import')}
    files = sorted(p for p in ROOT.rglob('*') if p.is_file())
    kotlin = lines = 0
    for path in files:
        if path.suffix not in ('.kt', '.java', '.xml', '.txt'):
            continue
        text = path.read_text(encoding='utf-8')
        size = len(text.splitlines())
        relative = path.relative_to(ROOT)
        if size > 300:
            hits['long-file'].append(f'{relative} ({size})')
        if path.suffix == '.kt':
            kotlin += 1
            lines += size

            def report(key, n, detail=''):
                hits[key].append(f'{relative}:{n} {detail}'.rstrip())

            scan(text, report)
    print(f'files={len(files)} kotlin={kotlin} kotlin-lines={lines}')
    for key, entries in hits.items():
        print(f'{key}: {len(entries)}')
        for entry in entries:
            print(' ', entry)


if __name__ == '__main__':
    main()
