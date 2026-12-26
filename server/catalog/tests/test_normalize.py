from django.test import SimpleTestCase

from catalog.normalize import isbn13_to_10, normalize_title, to_isbn13


class NormalizeTitleTests(SimpleTestCase):
    def test_lower_case_without_accents_or_punctuation(self):
        self.assertEqual(normalize_title("  L'Écume des jours !  "), 'l ecume des jours')
        self.assertEqual(normalize_title('Le Trône de fer'), 'le trone de fer')
        self.assertEqual(normalize_title('Straße'), 'strasse')
        self.assertEqual(normalize_title('---'), '')


class IsbnTests(SimpleTestCase):
    def test_valid_isbn13_is_kept(self):
        self.assertEqual(to_isbn13('978-2-07-061275-8'), '9782070612758')

    def test_isbn10_is_converted(self):
        self.assertEqual(to_isbn13('2-07-061275-9'), '9782070612758')
        self.assertEqual(to_isbn13('080442957X'), '9780804429573')

    def test_wrong_check_digit_is_refused(self):
        for value in ['9782070612757', '2070612751', '1234567890123', '97820706127', 'abc', '']:
            with self.subTest(value=value):
                self.assertIsNone(to_isbn13(value))

    def test_ean_that_is_not_a_book_is_refused(self):
        # A valid EAN-13 outside the 978/979 "Bookland" prefixes (OEU-3, rule 3).
        self.assertIsNone(to_isbn13('4006381333931'))

    def test_isbn13_to_10(self):
        self.assertEqual(isbn13_to_10('9782070612758'), '2070612759')
        self.assertEqual(isbn13_to_10('9780804429573'), '080442957X')
        self.assertIsNone(isbn13_to_10('9791032305690'))
