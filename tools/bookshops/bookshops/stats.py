"""Statistics on the Ministry file: counts, invalid values, probable duplicates."""

import re
from collections import Counter, defaultdict

from .normalize import normalize_name

NO_LABEL = 'none'

# Column -> pattern a non-empty value must match. INSEE codes of Corsica start with 2A / 2B.
PATTERNS = {
    'insee_code': re.compile(r'^(\d{5}|2[AB]\d{3})$'),
    'postcode': re.compile(r'^\d{5}$'),
    'label': re.compile(r'^(LIR|LR)$'),
}
REQUIRED = ('name', 'assortment', 'commune', 'insee_code', 'postcode', 'department', 'region')


def compute(rows):
    return {
        'total': len(rows),
        'communes': len({r['insee_code'] for r in rows if r['insee_code']}),
        'by_region': _count(rows, 'region'),
        'by_department': _count(rows, 'department'),
        'by_assortment': _count(rows, 'assortment'),
        'by_label': _count(rows, 'label', empty=NO_LABEL),
        'problems': problems(rows),
        'duplicates': duplicates(rows),
    }


def problems(rows):
    """Per column: number of empty required values and of values not matching their pattern."""
    result = {}
    for column in sorted(set(REQUIRED) | set(PATTERNS)):
        empty = sum(1 for r in rows if not r[column]) if column in REQUIRED else 0
        pattern = PATTERNS.get(column)
        invalid = sum(1 for r in rows if r[column] and pattern and not pattern.match(r[column]))
        if empty or invalid:
            result[column] = {'empty': empty, 'invalid': invalid}
    return result


def duplicates(rows):
    """Groups of bookshops with the same INSEE code and the same normalised name.

    The file has no address, so such a group can be one shop listed twice ("LIBRAIRIE ZANNINI" / "ZANNINI")
    or several real branches of the same shop (5 "OMBRES BLANCHES" in Toulouse, with different assortments).
    `identical` counts the rows of the group that repeat another one on every column: those are certain
    duplicates.
    """
    groups = defaultdict(list)
    for row in rows:
        groups[(row['insee_code'], normalize_name(row['name']))].append(row)
    found = []
    for (code, _), group in groups.items():
        if len(group) < 2:
            continue
        distinct = {tuple(sorted(r.items())) for r in group}
        found.append({
            'commune': group[0]['commune'],
            'insee_code': code,
            'names': [r['name'] for r in group],
            'assortments': [r['assortment'] for r in group],
            'identical': len(group) - len(distinct),
        })
    return sorted(found, key=lambda d: (d['insee_code'], d['names']))


def format_text(stats, meta=None):
    lines = []
    if meta:
        lines += [f'File: {meta["file"]} (release of {meta.get("last_modified") or "?"}, '
                  f'downloaded {meta["downloaded_at"]})', '']
    lines += [f'Bookshops: {stats["total"]}', f'Distinct communes: {stats["communes"]}', '']
    for title, key in (('By label', 'by_label'), ('By assortment', 'by_assortment'),
                       ('By region', 'by_region'), ('By department', 'by_department')):
        lines.append(f'{title}:')
        width = max((len(k) for k in stats[key]), default=0)
        lines += [f'  {k.ljust(width)}  {v:>5}' for k, v in stats[key].items()]
        lines.append('')
    lines.append('Empty or invalid values:')
    if stats['problems']:
        lines += [f'  {col}: {p["empty"]} empty, {p["invalid"]} invalid' for col, p in stats['problems'].items()]
    else:
        lines.append('  none')
    dups = stats['duplicates']
    identical = sum(d['identical'] for d in dups)
    lines += ['', f'Same name in the same commune: {len(dups)} groups, {identical} rows identical to another one',
              '  (a group can be one shop listed twice or several branches; * = identical rows)']
    for d in dups:
        shops = ' / '.join(f'{n} [{a}]' for n, a in zip(d['names'], d['assortments']))
        mark = '*' if d['identical'] else ' '
        lines.append(f'{mark} {d["commune"]} ({d["insee_code"]}): {shops}')
    return '\n'.join(lines)


def _count(rows, column, empty='(empty)'):
    """Counts sorted by decreasing number, then name."""
    counts = Counter(r[column] or empty for r in rows)
    return dict(sorted(counts.items(), key=lambda kv: (-kv[1], kv[0])))
