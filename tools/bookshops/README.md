# Bookshops import

Scripts that import the French bookshops into vulubu (issue #43). They run **on a local machine**, not on
the server and not in CI. Python ≥ 3.12, standard library only: nothing to install.

## `fetch.py`: download the Ministry file and print statistics (#44)

Source: [Base des librairies en France](https://www.data.gouv.fr/datasets/base-des-librairies-en-france)
(Ministry of Culture, with the CNL, the SLF, Pass Culture and Sofia), Licence Ouverte v2. About 3,200
bookshops: name, assortment, label LIR / LR, commune, INSEE code, postcode, department, region. No address,
no coordinates, no SIRET.

```sh
cd tools/bookshops
python3 fetch.py                 # download the latest release if needed, then statistics
python3 fetch.py --json          # statistics as JSON
python3 fetch.py --force         # download again even if the local copy is up to date
python3 fetch.py --no-download   # statistics on the latest local copy, no network
python3 fetch.py --data-dir DIR  # keep the releases elsewhere (default: tools/bookshops/data/, git-ignored)
```

- The CSV is found through the data.gouv.fr dataset API (`--dataset-url` to change it), never by a fixed
  URL: its name changes with each release.
- Each release is kept as `<date>-<upstream name>.csv` with a `.json` next to it: URL, release date
  (`last_modified`), size, SHA-256, download date. Older releases are kept, to compare them later.
- A release already on disk (same URL and same `last_modified`) is not downloaded again.

### Statistics

Total, distinct communes (the number of Overpass queries the coordinates script will make), counts by
label, assortment, region and department, empty or invalid values per column, and bookshops with the
same name in the same commune.

Same name in the same commune does **not** always mean a duplicate: the file has no address, so it can be
one shop listed twice ("LIBRAIRIE ZANNINI" / "ZANNINI") or several real branches (5 "OMBRES BLANCHES" in
Toulouse, with different assortments). Rows equal on every column are marked `*`: those are certain
duplicates.

## Tests

```sh
cd tools/bookshops
python3 -m unittest discover -s tests -t .
```

data.gouv.fr is never called in the tests. They are run by hand, not in CI.
