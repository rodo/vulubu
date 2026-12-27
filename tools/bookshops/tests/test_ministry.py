import json
import tempfile
import unittest
from pathlib import Path

from bookshops import ministry

FIXTURE = Path(__file__).parent / 'fixtures' / 'bookshops.csv'
CSV_URL = 'https://static.example/resources/base/20260420-100849/202603-base-librairies-acces-ouvert.csv'


def resource(url=CSV_URL, last_modified='2026-04-20T10:08:49.718000+00:00', **extra):
    return {'id': 'r1', 'title': 'base.csv', 'url': url, 'format': 'csv', 'type': 'main',
            'last_modified': last_modified, **extra}


class FakeHttp:
    """Stands for data.gouv.fr: never call the network in tests."""

    def __init__(self, resources, content=b'csv content'):
        self.dataset = {'resources': resources}
        self.content = content
        self.calls = []

    def __call__(self, url):
        self.calls.append(url)
        if url == ministry.DATASET_API_URL:
            return json.dumps(self.dataset).encode()
        return self.content


class ReadBookshopsTest(unittest.TestCase):
    def test_bom_separator_and_column_names(self):
        rows = ministry.read_bookshops(FIXTURE)
        self.assertEqual(rows[0], {
            'name': 'LIBRAIRIE ZANNINI', 'assortment': 'Généraliste', 'label': '', 'commune': 'BOURG EN BRESSE',
            'insee_code': '01053', 'postcode': '01000', 'department': 'AIN', 'region': 'AUVERGNE RHONE ALPES',
        })

    def test_blank_lines_skipped(self):
        self.assertEqual(len(ministry.read_bookshops(FIXTURE)), 9)

    def test_missing_column_is_a_format_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'bad.csv'
            path.write_text('librairie;Commune\nX;Y\n', encoding='utf-8')
            with self.assertRaisesRegex(ministry.FormatError, 'missing columns .*insee_code'):
                ministry.read_bookshops(path)

    def test_empty_file_is_a_format_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'empty.csv'
            path.write_bytes(b'')
            with self.assertRaises(ministry.FormatError):
                ministry.read_bookshops(path)


class FindLatestResourceTest(unittest.TestCase):
    def test_newest_csv_main_resource(self):
        dataset = {'resources': [
            resource(url='https://x/old.csv', last_modified='2025-03-01T00:00:00'),
            resource(url='https://x/new.csv', last_modified='2026-04-20T00:00:00'),
            resource(url='https://x/doc.pdf', last_modified='2027-01-01T00:00:00', format='pdf'),
            resource(url='https://x/other.csv', last_modified='2027-01-01T00:00:00', type='documentation'),
        ]}
        self.assertEqual(ministry.find_latest_resource(dataset)['url'], 'https://x/new.csv')

    def test_no_csv(self):
        with self.assertRaises(ministry.FormatError):
            ministry.find_latest_resource({'resources': [resource(format='pdf')]})

    def test_release_stem(self):
        self.assertEqual(ministry.release_stem(resource()), '20260420-202603-base-librairies-acces-ouvert')


class FetchTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.data_dir = Path(self.tmp.name) / 'data'

    def tearDown(self):
        self.tmp.cleanup()

    def test_first_fetch_downloads_and_writes_metadata(self):
        http = FakeHttp([resource()], content=b'abc')
        meta, downloaded = ministry.fetch(self.data_dir, get=http)
        self.assertTrue(downloaded)
        self.assertEqual((self.data_dir / meta['file']).read_bytes(), b'abc')
        stored = json.loads((self.data_dir / '20260420-202603-base-librairies-acces-ouvert.json').read_text())
        self.assertEqual(stored, meta)
        self.assertEqual(meta['url'], CSV_URL)
        self.assertEqual(meta['size'], 3)
        self.assertEqual(meta['sha256'], 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad')
        self.assertEqual(meta['last_modified'], '2026-04-20T10:08:49.718000+00:00')

    def test_up_to_date_copy_not_downloaded_again(self):
        ministry.fetch(self.data_dir, get=FakeHttp([resource()]))
        http = FakeHttp([resource()])
        meta, downloaded = ministry.fetch(self.data_dir, get=http)
        self.assertFalse(downloaded)
        self.assertEqual(http.calls, [ministry.DATASET_API_URL])
        self.assertEqual(meta['file'], '20260420-202603-base-librairies-acces-ouvert.csv')

    def test_force_downloads_again(self):
        ministry.fetch(self.data_dir, get=FakeHttp([resource()]))
        http = FakeHttp([resource()])
        _, downloaded = ministry.fetch(self.data_dir, force=True, get=http)
        self.assertTrue(downloaded)
        self.assertEqual(http.calls, [ministry.DATASET_API_URL, CSV_URL])

    def test_new_release_downloaded_and_previous_kept(self):
        ministry.fetch(self.data_dir, get=FakeHttp([resource()]))
        new = resource(url='https://static.example/r/202703-base.csv', last_modified='2027-03-15T08:00:00+00:00')
        meta, downloaded = ministry.fetch(self.data_dir, get=FakeHttp([new]))
        self.assertTrue(downloaded)
        files = [m['file'] for m in ministry.local_releases(self.data_dir)]
        self.assertEqual(files, ['20260420-202603-base-librairies-acces-ouvert.csv', '20270315-202703-base.csv'])

    def test_release_with_missing_csv_ignored(self):
        meta, _ = ministry.fetch(self.data_dir, get=FakeHttp([resource()]))
        (self.data_dir / meta['file']).unlink()
        self.assertEqual(ministry.local_releases(self.data_dir), [])
        _, downloaded = ministry.fetch(self.data_dir, get=FakeHttp([resource()]))
        self.assertTrue(downloaded)

    def test_api_not_json_is_a_format_error(self):
        with self.assertRaises(ministry.FormatError):
            ministry.fetch(self.data_dir, get=lambda url: b'<html>maintenance</html>')

    def test_no_temporary_file_left(self):
        ministry.fetch(self.data_dir, get=FakeHttp([resource()]))
        self.assertEqual(sorted(p.name for p in self.data_dir.iterdir()), [
            '20260420-202603-base-librairies-acces-ouvert.csv', '20260420-202603-base-librairies-acces-ouvert.json'])
