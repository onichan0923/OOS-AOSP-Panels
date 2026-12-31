"""Small, version-independent lookups for the offline ROM checks."""

import re


def activity_block(manifest, name):
    """Read one activity from aapt's xmltree without depending on source line numbers."""
    lines = manifest.splitlines(keepends=True)
    matches = []
    for start, line in enumerate(lines):
        element = re.match(r'^(\s*)E:\s+activity(?:\s|$)', line)
        if not element:
            continue
        end = start + 1
        while end < len(lines):
            sibling = re.match(r'^(\s*)E:', lines[end])
            if sibling and len(sibling[1]) <= len(element[1]):
                break
            end += 1
        section = ''.join(lines[start:end])
        attributes = re.split(r'^\s*E:', ''.join(lines[start + 1:end]), maxsplit=1, flags=re.M)[0]
        if re.search(r'^\s*A:\s+android:name(?:\([^)]*\))?\s*=\s*"' + re.escape(name) + '"',
                     attributes, re.M):
            matches.append(section)
    assert len(matches) == 1, f'Expected one activity named {name}, found {len(matches)}'
    return matches[0]


def wifi_fragment(editor, wireless):
    """Follow references from WifiEditor to its actual Wi-Fi details subclass."""
    parent = 'Lcom/android/settings/wifi/details/WifiNetworkDetailsFragment;'
    matches = []
    for name in set(re.findall(r'L([\w$]+(?:/[\w$]+)*);', editor)):
        if name.startswith(('android/', 'java/', 'kotlin/')):
            continue
        for path in wireless.glob('smali*/' + name + '.smali'):
            if '.super ' + parent in path.read_text():
                matches.append(name)
    assert len(matches) == 1, f'Expected a single Wi-Fi details fragment, found {matches}'
    return matches[0]


def media_entry(manager):
    """Mirror the module's output-picker lookup and reject unknown argument types."""
    prefix = r'create\(Ljava/lang/String;ZLandroid/view/View;'
    token = r'Landroid/media/session/MediaSession\$Token;'
    pattern = re.compile(prefix + r'Z*' + token + r'Z*\)(?:V|Landroid/view/View;)')
    entries = []
    for line in manager.splitlines():
        if not line.startswith('.method '):
            continue
        *flags, signature = line.split()
        if not {'static', 'abstract', 'bridge'}.intersection(flags) and pattern.fullmatch(signature):
            if re.search(r'View;ZZZ' + token + r'Z\)', signature):
                return signature
            entries.append(signature)
    assert len(entries) == 1, f'Expected one media output entry, found {entries}'
    return entries[0]


def torch_operation(model):
    methods = re.findall(r'^\.method (?![^\n]*\bstatic\b)[^\n]* (setFlashlightLevel(?:\$\d+)?)\(IZ\)V$',
                         model, re.M)
    assert len(methods) == 1, f'Expected one torch brightness operation, found {methods}'
    return methods[0]


def privacy_worker(caller, prefix):
    """Follow new-instance instructions rather than relying on a coroutine ordinal."""
    owner = re.escape(prefix.replace('.', '/'))
    matches = set(re.findall(r'new-instance\s+\w+,\s+L(' + owner + r'\$\d+);', caller))
    assert len(matches) == 1, f'Expected one privacy worker under {prefix}, found {matches}'
    return matches.pop().replace('/', '.')
