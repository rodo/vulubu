#!/usr/bin/env python3
"""Download the Ministry of Culture bookshop file (if new), keep it locally, print statistics (issue #44).

    python3 fetch.py                 # download the latest release if needed, then statistics
    python3 fetch.py --force         # download again even if the local copy is up to date
    python3 fetch.py --no-download   # statistics on the latest local copy, no network
    python3 fetch.py --json          # statistics as JSON
"""

import argparse
import json
import sys
import urllib.error
from pathlib import Path

from bookshops import ministry, stats

DEFAULT_DATA_DIR = Path(__file__).resolve().parent / 'data'


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--data-dir', type=Path, default=DEFAULT_DATA_DIR,
                        help=f'where the releases are kept (default: {DEFAULT_DATA_DIR})')
    parser.add_argument('--dataset-url', default=ministry.DATASET_API_URL, help='data.gouv.fr dataset API URL')
    group = parser.add_mutually_exclusive_group()
    group.add_argument('--force', action='store_true', help='download even if the local copy is up to date')
    group.add_argument('--no-download', action='store_true', help='use the latest local copy, no network')
    parser.add_argument('--json', action='store_true', help='print the statistics as JSON')
    args = parser.parse_args(argv)

    try:
        if args.no_download:
            releases = ministry.local_releases(args.data_dir)
            if not releases:
                parser.exit(1, f'no local release in {args.data_dir}: run without --no-download first\n')
            meta = releases[-1]
        else:
            meta, downloaded = ministry.fetch(args.data_dir, force=args.force, dataset_url=args.dataset_url)
            state = 'downloaded' if downloaded else 'already up to date'
            print(f'{meta["file"]}: {state}', file=sys.stderr)
        rows = ministry.read_bookshops(args.data_dir / meta['file'])
    except (urllib.error.URLError, TimeoutError) as exc:
        parser.exit(1, f'network error: {exc}\n')
    except ministry.FormatError as exc:
        parser.exit(1, f'unexpected format: {exc}\n')

    result = stats.compute(rows)
    if args.json:
        print(json.dumps({'release': meta, 'stats': result}, indent=2, ensure_ascii=False))
    else:
        print(stats.format_text(result, meta))


if __name__ == '__main__':
    main()
