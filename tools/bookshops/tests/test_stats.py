import json
import unittest
from pathlib import Path

from bookshops import ministry, stats

FIXTURE = Path(__file__).parent / 'fixtures' / 'bookshops.csv'


class StatsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.stats = stats.compute(ministry.read_bookshops(FIXTURE))

    def test_counts(self):
        s = self.stats
        self.assertEqual(s['total'], 9)
        self.assertEqual(s['communes'], 5)
        self.assertEqual(s['by_label'], {'none': 4, 'LIR': 3, 'LR': 1, 'XX': 1})
        self.assertEqual(s['by_assortment'], {'Généraliste': 6, 'BD et Mangas': 2, 'Jeunesse': 1})
        self.assertEqual(s['by_region']['AUVERGNE RHONE ALPES'], 5)
        self.assertEqual(s['by_region']['(empty)'], 1)
        self.assertEqual(list(s['by_department'])[0], 'AIN')

    def test_problems(self):
        self.assertEqual(self.stats['problems'], {
            'department': {'empty': 1, 'invalid': 0},
            'insee_code': {'empty': 0, 'invalid': 1},
            'label': {'empty': 0, 'invalid': 1},
            'name': {'empty': 1, 'invalid': 0},
            'postcode': {'empty': 0, 'invalid': 1},
            'region': {'empty': 1, 'invalid': 0},
        })

    def test_corsica_insee_code_is_valid(self):
        self.assertNotIn('2A004', [d['insee_code'] for d in self.stats['duplicates']])
        rows = [r for r in ministry.read_bookshops(FIXTURE) if r['insee_code'] == '2A004']
        self.assertEqual(stats.problems(rows), {})

    def test_duplicates(self):
        self.assertEqual(self.stats['duplicates'], [
            {'commune': 'BOURG EN BRESSE', 'insee_code': '01053', 'names': ['LIBRAIRIE ZANNINI', 'ZANNINI'],
             'assortments': ['Généraliste', 'Généraliste'], 'identical': 0},
            {'commune': 'TOULOUSE', 'insee_code': '31555', 'names': ['OMBRES BLANCHES', 'OMBRES BLANCHES'],
             'assortments': ['Généraliste', 'BD et Mangas'], 'identical': 0},
            {'commune': 'GRENOBLE', 'insee_code': '38185', 'names': ['GIBERT JOSEPH', 'GIBERT JOSEPH'],
             'assortments': ['Généraliste', 'Généraliste'], 'identical': 1},
        ])

    def test_json_serialisable(self):
        json.dumps(self.stats)

    def test_text(self):
        text = stats.format_text(self.stats, {'file': 'f.csv', 'last_modified': '2026-04-20', 'downloaded_at': 'now'})
        self.assertIn('Bookshops: 9', text)
        self.assertIn('Distinct communes: 5', text)
        self.assertIn('Same name in the same commune: 3 groups, 1 rows identical to another one', text)
        self.assertIn('* GRENOBLE (38185): GIBERT JOSEPH [Généraliste] / GIBERT JOSEPH [Généraliste]', text)
        self.assertIn('  BOURG EN BRESSE (01053): LIBRAIRIE ZANNINI [Généraliste] / ZANNINI [Généraliste]', text)
        self.assertIn('  insee_code: 0 empty, 1 invalid', text)
