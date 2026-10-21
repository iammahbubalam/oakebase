"""Regenerate the endpoint tables of docs/web/architecture/api-inventory.md.

    pnpm api:inventory          rewrite the tables between the markers in api-inventory.md
    pnpm api:inventory:check    fail if the tables are out of date

Joins web/src/generated/openapi.json (paths, params, headers, response shapes) with a scan of
core/**/internal/web/*Controller.java and the service methods they call (permission + scope).
"""
import glob, json, os, re, sys, collections

ROOT = os.path.join(os.path.dirname(__file__), '..', '..', 'core', 'src', 'main', 'java', 'com', 'oakebase')
SPEC = json.load(open(os.path.join(os.path.dirname(__file__), '..', 'src', 'generated', 'openapi.json')))

perm_code = {}
for f in sorted(glob.glob(f'{ROOT}/**/*Permission.java', recursive=True)):
    src = open(f).read()
    m = re.search(r'enum\s+(\w+Permission)\s+implements', src)
    if m:
        for c, code in re.findall(r'^\s*([A-Z_]+)\(\s*"([A-Z_.]+)"', src, re.M):
            perm_code[f'{m.group(1)}.{c}'] = code

classes = collections.defaultdict(list)
for f in sorted(glob.glob(f'{ROOT}/**/*.java', recursive=True)):  # sorted: the same answer every run
    classes[os.path.basename(f)[:-5]].append(f)


def body_of(src, start):
    i = src.index('{', start)
    depth = 0
    for j in range(i, len(src)):
        if src[j] == '{':
            depth += 1
        elif src[j] == '}':
            depth -= 1
            if depth == 0:
                return src[i:j + 1]
    return src[i:]


cache = {}


def methods(cls):
    if cls not in cache:
        files = classes.get(cls)
        if not files:
            cache[cls] = ('', {}, {})
        else:
            src = open(files[0]).read()
            meths = collections.defaultdict(list)
            for m in re.finditer(r'(?m)^    (?! )(?:(?:public|protected|private|static|final|synchronized|default)\s+)*(?:<[^>]+>\s+)?[\w.<>\[\],?]+(?:<[^()]*?>)?\s+(\w+)\s*\(', src):
                try:
                    meths[m.group(1)].append(body_of(src, m.end()))
                except ValueError:
                    pass
            fields = dict((n, t) for t, n in re.findall(r'private final (\w+)\s+(\w+);', src))
            cache[cls] = (src, meths, fields)
    return cache[cls]


def analyse(cls, method, depth=0, seen=None):
    """-> (perms: {code: kind}, scopes: set) following same-class helpers and other services' require* helpers."""
    seen = seen if seen is not None else set()
    if (cls, method) in seen or depth > 4:
        return {}, set()
    seen.add((cls, method))
    src, meths, fields = methods(cls)
    perms, scopes = {}, set()
    for b in meths.get(method, []):
        for kind, p in re.findall(r'authorization\.(require|has)\(\s*(\w+Permission\.\w+)', b):
            perms.setdefault(perm_code.get(p, p), kind)
        for p in re.findall(r'(\w+Permission\.[A-Z_]+)', b):
            perms.setdefault(perm_code.get(p, p), 'require')
        for sc in re.findall(r'ScopeRef\.(organization|branch|warehouse)\(', b):
            scopes.add(sc)
        if 'superAdmin()' in b:
            perms.setdefault('super admin', 'require')
        for callee in sorted(set(re.findall(r'(?<![\w.])(\w+)\(', b))):
            if callee in meths and callee != method:
                p2, s2 = analyse(cls, callee, depth + 1, seen)
                for k, v in p2.items():
                    perms.setdefault(k, v)
                scopes |= s2
        for fld, meth in sorted(set(re.findall(r'\b(\w+)\.(\w+)\(', b))):
            if fld in fields and (meth.startswith('require') or meth in ('describe',)):
                p2, s2 = analyse(fields[fld], meth, depth + 1, seen)
                for k, v in p2.items():
                    perms.setdefault(k, v)
                scopes |= s2
    return perms, scopes


rows = []
for f in sorted(glob.glob(f'{ROOT}/**/internal/web/*Controller.java', recursive=True)):
    src = open(f).read()
    module = f.split('com/oakebase/')[1].split('/')[0]
    m = re.search(r'@RequestMapping\("([^"]*)"\)\s*(?:public\s+)?(?:final\s+)?class', src)
    base = m.group(1) if m else ''
    fields = dict((n, t) for t, n in re.findall(r'private final (\w+)\s+(\w+);', src))
    for mm in re.finditer(r'@(Get|Post|Put|Patch|Delete)Mapping(?:\((?:value\s*=\s*)?"([^"]*)"[^)]*\)|\(\))?', src):
        verb, sub = mm.group(1).upper(), mm.group(2) or ''
        try:
            b = body_of(src, mm.end())
        except ValueError:
            continue
        sig = src[mm.end():src.index('{', mm.end())]
        jname = (re.search(r'(\w+)\s*\(', sig) or [None, '?'])[1]
        perms, scopes = {}, set()
        for fld, meth in re.findall(r'\b(\w+)\.(\w+)\(', b):
            if fld in fields and fields[fld] not in ('AuthorizationService',):
                p2, s2 = analyse(fields[fld], meth)
                for k, v in p2.items():
                    perms.setdefault(k, v)
                scopes |= s2
            if fld == 'authorization' and meth == 'current' and not perms:
                perms.setdefault('signed in', 'require')
        rows.append(dict(module=module, method=verb, path=(base + ('/' + sub.lstrip('/') if sub else '')) or '/',
                         java=jname, perms=perms, scopes=scopes))

# ---- join with the spec
def norm(p):
    return re.sub(r'\{[^}]+\}', '{}', p.rstrip('/'))

ops = {}
for p, item in SPEC['paths'].items():
    for verb, op in item.items():
        if verb in ('get', 'post', 'put', 'patch', 'delete'):
            ops[(verb.upper(), norm(p))] = (p, op)

CONDITIONAL = {'ACCOUNTING.CONTROL_ADJUST': 'only for a receivable or payable line, naming its party'}
PUBLIC = {'/api/v1/recurring-order-templates/due/drafts': 'SALES.SELL @ each template\'s warehouse (checked in `SalesOrderService.planDraft`)', '/api/v1/auth/login': 'public (rate-limited)', '/api/v1/auth/refresh': 'public (refresh token)',
          '/api/v1/auth/logout': 'public (refresh token)', '/.well-known/jwks.json': 'public',
          '/api/v1/settings': 'each setting\'s own read permission at the place - only readable settings are listed; `manageable` says which the caller may change (`SettingsService`, core plan 42)',
          '/api/v1/settings/{key}': 'the setting\'s own manage permission at the place, or at its container for a setting that loosens a control (`SettingsService`); each setting names both in `GET /settings`'}


def resp_shape(op):
    for code in ('200', '201', '204'):
        r = op['responses'].get(code)
        if r is not None:
            sch = r.get('content', {}).get('application/json', {}).get('schema', {})
            ref = sch.get('$ref', '').split('/')[-1]
            if sch.get('type') == 'array':
                return code, 'array of ' + sch['items'].get('$ref', '').split('/')[-1]
            return code, ref or '—'
    return '?', '?'


out = []
missing = []
MODULES = ['identity', 'organization', 'catalog', 'customer', 'supplier', 'inventory', 'purchasing', 'sales', 'accounting', 'platform']
TITLE = {'identity': 'identity — sign-in, users, roles, sessions', 'organization': 'organization — organizations, branches, warehouses',
         'catalog': 'catalog — products, categories, units, tax codes, prices', 'customer': 'customer — customers, addresses, contacts, interactions',
         'supplier': 'supplier — suppliers, addresses, contacts', 'inventory': 'inventory — stock, batches, adjustments, transfers, reservations',
         'purchasing': 'purchasing — PO → receipt → invoice → payment, direct purchase', 'sales': 'sales — order → delivery → invoice → receipt, quick sale, templates, prices',
         'accounting': 'accounting — chart, fiscal calendar, journal, ledger reads', 'platform': 'platform — audit log, signing keys'}
counts = collections.Counter()
for mod in MODULES:
    rs = [r for r in rows if r['module'] == mod]
    out.append(f'\n### {TITLE[mod]} ({len(rs)})\n')
    out.append('| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |')
    out.append('|---|---|---|---|---|---|---|---|')
    for r in rs:
        hit = ops.pop((r['method'], norm(r['path'])), None)
        if not hit:
            missing.append(r)
            continue
        p, op = hit
        q = [x['name'] + ('*' if x.get('required') else '') for x in op.get('parameters', []) if x['in'] == 'query']
        hdr = {x['name']: x.get('required', False) for x in op.get('parameters', []) if x['in'] == 'header'}
        idem = '**required**' if hdr.get('Idempotency-Key') else ('optional' if 'Idempotency-Key' in hdr else '—')
        ifm = '**required**' if hdr.get('If-Match') else ('optional' if 'If-Match' in hdr else '—')
        code, shape = resp_shape(op)
        if shape.startswith('CursorPage'):
            counts['cursor list'] += 1
        if idem == '**required**':
            counts['idem required'] += 1
        if idem == 'optional':
            counts['idem optional'] += 1
        if ifm == '**required**':
            counts['if-match'] += 1
        if p in PUBLIC:
            perm = PUBLIC[p]
        else:
            ps = r['perms']
            req = [k for k, v in ps.items() if v == 'require']
            has = [k for k, v in ps.items() if v == 'has']
            names = sorted(req) or sorted(has)
            # A permission that applies only to some requests, not to every call of the endpoint.
            names = [f"{n} ({CONDITIONAL[n]})" if n in CONDITIONAL else n for n in names]
            perm = ', '.join(names) if names else 'signed in'
            if names and not req:
                perm += ' (filters)'
            sc = r['scopes']
            if 'UOM' in perm or 'TAX_CODE' in perm:
                perm += ' (global)'
            elif sc:
                perm += ' @ ' + ' or '.join(s for s in ('organization', 'branch', 'warehouse') if s in sc)
        out.append(f"| {r['method']} | `{p}{'?' + '&'.join(q) if q else ''}` | `{op.get('operationId')}` | {code} | `{shape}` | {perm} | {idem} | {ifm} |")
DOC = os.path.join(os.path.dirname(__file__), '..', '..', 'docs', 'web', 'architecture', 'api-inventory.md')
START, END = '<!-- tables:start -->', '<!-- tables:end -->'
tables = '\n'.join(out).strip() + '\n'
doc = open(DOC).read()
if START not in doc or END not in doc:
    sys.exit(f'{DOC}: markers {START} / {END} not found')
head, rest = doc.split(START, 1)
_, tail = rest.split(END, 1)
new = head + START + '\n' + tables + END + tail
if '--check' in sys.argv:
    if new != doc:
        sys.exit('api-inventory.md is out of date. Run: pnpm api:inventory')
    print('api-inventory.md is up to date.')
elif '--write' in sys.argv:
    open(DOC, 'w').write(new)
    print('Wrote', os.path.normpath(DOC))
else:
    print(tables)
print(f'<!-- rows {len(rows)} spec-only {len(ops)} controller-only {len(missing)} {dict(counts)} -->', file=sys.stderr)
for k in ops:
    print('SPEC-ONLY', k, file=sys.stderr)
for r in missing:
    print('NOT-IN-SPEC', r['method'], r['path'], file=sys.stderr)
