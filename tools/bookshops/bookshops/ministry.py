"""Ministry of Culture "Base des librairies en France": find, download and read the CSV.

The file is found through the data.gouv.fr dataset API, never by a fixed URL: its name changes with each
release. Each release is kept in the data folder next to a JSON file with its metadata.
"""

import csv
import hashlib
import io
import json
import os
import re
import tempfile
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

DATASET_API_URL = 'https://www.data.gouv.fr/api/1/datasets/base-des-librairies-en-france/'
USER_AGENT = 'vulubu-bookshops/0.1 (bookshop import script)'

# Raw column name (stripped, lower case) -> our name. The upstream header has a trailing space in
# "code_commune " and mixed case: both are normalised away.
COLUMNS = {
    'librairie': 'name',
    'assortiment': 'assortment',
    'label': 'label',
    'commune': 'commune',
    'code_commune': 'insee_code',
    'code_postal': 'postcode',
    'departement': 'department',
    'region': 'region',
}


class FormatError(Exception):
    """The file or the API answer does not have the expected shape (upstream format change)."""


def http_get(url, timeout=60):
    request = urllib.request.Request(url, headers={'User-Agent': USER_AGENT})
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return response.read()


def find_latest_resource(dataset):
    """The newest CSV resource of the dataset (API answer already decoded)."""
    resources = [
        r for r in dataset.get('resources', [])
        if (r.get('format') or '').lower() == 'csv' and r.get('type', 'main') == 'main' and r.get('url')
    ]
    if not resources:
        raise FormatError('no CSV resource in the dataset')
    return max(resources, key=lambda r: r.get('last_modified') or '')


def release_stem(resource):
    """File name (without extension) of a release: last modification date + upstream file name."""
    date = (resource.get('last_modified') or '')[:10].replace('-', '') or 'undated'
    base = Path(resource['url'].split('?')[0]).stem
    return f'{date}-{re.sub(r"[^A-Za-z0-9._-]+", "-", base)}'


def local_releases(data_dir):
    """Metadata of the releases already downloaded, newest last."""
    releases = []
    for meta_path in Path(data_dir).glob('*.json'):
        meta = json.loads(meta_path.read_text(encoding='utf-8'))
        if (Path(data_dir) / meta['file']).exists():
            releases.append(meta)
    return sorted(releases, key=lambda m: (m.get('last_modified') or '', m['downloaded_at']))


def find_local(data_dir, resource):
    """The local copy of this release, if it was already downloaded."""
    for meta in local_releases(data_dir):
        if meta['url'] == resource['url'] and meta.get('last_modified') == resource.get('last_modified'):
            return meta
    return None


def download(resource, data_dir, get=http_get):
    """Download a release into data_dir (atomically) and write its metadata; return the metadata."""
    data_dir = Path(data_dir)
    data_dir.mkdir(parents=True, exist_ok=True)
    content = get(resource['url'])
    stem = release_stem(resource)
    csv_path = data_dir / f'{stem}.csv'
    _write_atomic(csv_path, content)
    meta = {
        'file': csv_path.name,
        'url': resource['url'],
        'resource_id': resource.get('id'),
        'title': resource.get('title'),
        'last_modified': resource.get('last_modified'),
        'size': len(content),
        'sha256': hashlib.sha256(content).hexdigest(),
        'downloaded_at': datetime.now(timezone.utc).isoformat(timespec='seconds'),
    }
    _write_atomic(data_dir / f'{stem}.json', (json.dumps(meta, indent=2, ensure_ascii=False) + '\n').encode())
    return meta


def fetch(data_dir, force=False, dataset_url=DATASET_API_URL, get=http_get):
    """Make sure the latest release is on disk. Return (metadata, downloaded)."""
    try:
        dataset = json.loads(get(dataset_url))
    except json.JSONDecodeError as exc:
        raise FormatError(f'the dataset API did not answer JSON: {exc}') from exc
    resource = find_latest_resource(dataset)
    if not force:
        meta = find_local(data_dir, resource)
        if meta:
            return meta, False
    return download(resource, data_dir, get), True


def read_bookshops(path):
    """Rows of the CSV as dicts with our column names, values stripped."""
    text = Path(path).read_bytes().decode('utf-8-sig')
    reader = csv.reader(io.StringIO(text), delimiter=';')
    try:
        header = next(reader)
    except StopIteration:
        raise FormatError(f'{path}: empty file') from None
    names = [COLUMNS.get(h.strip().lower()) for h in header]
    missing = sorted(set(COLUMNS.values()) - set(names))
    if missing:
        raise FormatError(f'{path}: missing columns {", ".join(missing)} (header: {header})')
    rows = []
    for values in reader:
        if not any(v.strip() for v in values):
            continue
        rows.append({name: value.strip() for name, value in zip(names, values) if name})
    return rows


def _write_atomic(path, content):
    fd, tmp = tempfile.mkstemp(dir=path.parent, prefix=f'.{path.name}.')
    try:
        with os.fdopen(fd, 'wb') as f:
            f.write(content)
        os.replace(tmp, path)
    except BaseException:
        os.unlink(tmp)
        raise
