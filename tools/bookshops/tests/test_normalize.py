import unittest

from bookshops.normalize import normalize_name


class NormalizeNameTest(unittest.TestCase):
    def test_leading_librairie_and_articles_removed(self):
        self.assertEqual(normalize_name('LIBRAIRIE ZANNINI'), 'zannini')
        self.assertEqual(normalize_name('La Librairie de la Place aux Herbes'), 'place aux herbes')
        self.assertEqual(normalize_name("L'Écume des pages"), 'ecume des pages')

    def test_only_leading_words_removed(self):
        self.assertEqual(normalize_name('DANS MA LIBRAIRIE'), 'dans ma librairie')

    def test_accents_punctuation_and_spaces(self):
        self.assertEqual(normalize_name("POP' UP  ET CIE"), 'pop up et cie')
        self.assertEqual(normalize_name("POP'UP ET CIE"), 'pop up et cie')
        self.assertEqual(normalize_name('Mieux-être'), 'mieux etre')
        self.assertEqual(normalize_name("PAPETERIE DE L'ENSEIGNEMENT"), normalize_name('PAPETERIE DE L ENSEIGNEMENT'))

    def test_never_empty(self):
        self.assertEqual(normalize_name('LIBRAIRIE'), 'librairie')
        self.assertEqual(normalize_name('LA LIBRAIRIE'), 'la librairie')
