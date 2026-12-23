#!/usr/bin/env python3
"""Turn the design pages (design/*.dc.html) into plain offline pages for the
Android app (app/src/main/assets/www). Run from the repository root:

    python3 tools/convert.py
"""
import html
import json
import os
import re
import shutil
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DESIGN = os.path.join(ROOT, 'design')
WEB = os.path.join(ROOT, 'web')
OUT = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'www')

PAGES = ['BlueHome', 'Energy', 'Settings', 'Music', 'Ambient', 'Buddy']

BLOBS = json.load(open(os.path.join(DESIGN, 'img', 'blobs.json')))


def parse(name):
    src = open(os.path.join(DESIGN, name + '.dc.html'), encoding='utf-8').read()
    body = re.search(r'<x-dc>(.*)</x-dc>', src, re.S)
    if not body:
        sys.exit('no <x-dc> in ' + name)
    body = body.group(1)
    helmet = ''
    m = re.search(r'<helmet>(.*?)</helmet>', body, re.S)
    if m:
        helmet = m.group(1)
        body = body[:m.start()] + body[m.end():]
    # drop remote font links, the app ships Rubik locally
    helmet = re.sub(r'<link[^>]*fonts\.(googleapis|gstatic)\.com[^>]*>', '', helmet)
    sm = re.search(r'<script type="text/x-dc" data-dc-script(?: data-props=("[^"]*"|\'[^\']*\'))?>(.*?)</script>', src, re.S)
    props, script = '', ''
    if sm:
        props = html.unescape(sm.group(1)[1:-1]) if sm.group(1) else ''
        script = sm.group(2)
    imports = sorted(set(re.findall(r'<dc-import name="([^"]+)"', body)))
    return {'body': fix(body), 'helmet': fix(helmet), 'props': props, 'script': script, 'imports': imports}


def fix(text):
    def blob(m):
        key = m.group(1)
        if key not in BLOBS:
            sys.exit('unknown image blob ' + key)
        return 'img/' + BLOBS[key]
    text = re.sub(r'/_blob/([0-9a-f]{32})', blob, text)
    text = re.sub(r'href="([A-Za-z0-9_-]+)\.dc\.html"', r'href="\1.html"', text)
    return text


def auto_theme(props):
    """The car follows the clock: theme default becomes 'auto'."""
    if not props:
        return props
    spec = json.loads(props)
    if 'theme' in spec:
        spec['theme']['default'] = 'auto'
    return json.dumps(spec)


def collect(name, seen):
    if name in seen:
        return
    seen[name] = parse(name)
    for dep in seen[name]['imports']:
        collect(dep, seen)


def drop_reduced_motion(css):
    """Remove @media (prefers-reduced-motion) blocks. On the head unit that
    query follows the developer option that turns off Android animations,
    which would freeze the road, tyres and energy flow for good."""
    out, i = [], 0
    key = '@media (prefers-reduced-motion'
    while True:
        j = css.find(key, i)
        if j < 0:
            out.append(css[i:])
            return ''.join(out)
        out.append(css[i:j])
        k = css.index('{', j)
        depth = 0
        while True:
            if css[k] == '{':
                depth += 1
            elif css[k] == '}':
                depth -= 1
                if depth == 0:
                    break
            k += 1
        i = k + 1


def build_page(page):
    comps = {}
    collect(page, comps)
    main = comps.pop(page)
    styles = [drop_reduced_motion(h) for h in [main['helmet']] + [c['helmet'] for c in comps.values()]]
    out = ['<!doctype html>', '<html lang="en">', '<head>', '<meta charset="utf-8">',
           '<meta name="viewport" content="width=device-width, initial-scale=1, user-scalable=no">',
           '<title>%s</title>' % page,
           '<link rel="stylesheet" href="fonts/rubik.css">',
           '<link rel="stylesheet" href="leaflet.css">',
           '<link rel="stylesheet" href="app.css">']
    out += styles
    out += ['</head>', '<body>', '<div id="dc-stage"></div>']
    out.append('<template data-dc-component="__main">%s</template>' % main['body'])
    out.append('<script type="text/x-dc" data-dc-script="__main" data-props="%s">%s</script>'
               % (html.escape(auto_theme(main['props']), quote=True), main['script']))
    for cname, c in comps.items():
        out.append('<template data-dc-component="%s">%s</template>' % (cname, c['body']))
        out.append('<script type="text/x-dc" data-dc-script="%s" data-props="%s">%s</script>'
                   % (cname, html.escape(c['props'], quote=True), c['script']))
    out += ['<script src="live.js"></script>', '<script src="leaflet.js"></script>',
            '<script src="dc-lite.js"></script>', '<script src="map.js"></script>', '</body>', '</html>']
    with open(os.path.join(OUT, page + '.html'), 'w', encoding='utf-8') as f:
        f.write('\n'.join(out))


def main():
    if os.path.isdir(OUT):
        shutil.rmtree(OUT)
    os.makedirs(os.path.join(OUT, 'img'))
    for f in os.listdir(os.path.join(DESIGN, 'img')):
        if f.endswith(('.png', '.webp')):
            shutil.copy(os.path.join(DESIGN, 'img', f), os.path.join(OUT, 'img', f))
        elif os.path.isdir(os.path.join(DESIGN, 'img', f)):
            # art sets such as Pip's body parts (design/img/pip)
            shutil.copytree(os.path.join(DESIGN, 'img', f), os.path.join(OUT, 'img', f))
    shutil.copytree(os.path.join(WEB, 'fonts'), os.path.join(OUT, 'fonts'))
    # Pip's robot sounds (made by tools/robo_sounds.js)
    if os.path.isdir(os.path.join(WEB, 'sounds')):
        shutil.copytree(os.path.join(WEB, 'sounds'), os.path.join(OUT, 'sounds'))
    for f in os.listdir(os.path.join(WEB, 'runtime')):
        shutil.copy(os.path.join(WEB, 'runtime', f), os.path.join(OUT, f))
    for p in PAGES:
        build_page(p)
    print('built', ', '.join(PAGES), '->', os.path.relpath(OUT, ROOT))


if __name__ == '__main__':
    main()
