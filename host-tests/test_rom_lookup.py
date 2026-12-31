"""Run with python3 -B -m unittest discover -s host-tests."""
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from rom_lookup import activity_block, media_entry, privacy_worker, torch_operation, wifi_fragment


class RomLookupTest(unittest.TestCase):
    def test_activity_can_move_without_inheriting_neighbour_attributes(self):
        name = 'com.oplus.wirelesssettings.wifi.detail.WifiEditor'
        for number in (42, 601, 602):
            manifest = f'''  E: activity (line=20)
    A: android:name="com.example.Previous"
    E: meta-data (line=21)
      A: android:name="{name}"
  E: activity (line={number})
    A: android:name(0x01010003)="{name}" (Raw: "{name}")
    E: intent-filter
      E: action
        A: android:name="wireless.settings.WIFI_EDITOR"
  E: service (line=700)
    A: android:exported(0x01010010)=true
'''
            result = activity_block(manifest, name)
            self.assertIn('wireless.settings.WIFI_EDITOR', result)
            self.assertNotIn('exported', result)
            self.assertNotIn('Previous', result)
            with self.assertRaises(AssertionError):
                activity_block(manifest + manifest, name)

    def test_wifi_editor_must_reference_one_details_fragment(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            dex = root / 'smali_classes4' / 'a'
            dex.mkdir(parents=True)
            parent = '.super Lcom/android/settings/wifi/details/WifiNetworkDetailsFragment;'
            (dex / 'g.smali').write_text(parent)
            (dex / 'other.smali').write_text(parent)
            editor = 'const-class v2, La/g;\ninvoke-virtual {v2}, Ljava/lang/Class;->getName()'
            self.assertEqual('a/g', wifi_fragment(editor, root))
            with self.assertRaises(AssertionError):
                wifi_fragment(editor + '\nconst-class v4, La/other;', root)
            with self.assertRaises(AssertionError):
                wifi_fragment('const-class v2, La/missing;', root)

    def test_output_entry_filters_unknown_parameters_and_rejects_ambiguity(self):
        prefix = '.method public create(Ljava/lang/String;ZLandroid/view/View;'
        end = 'Landroid/media/session/MediaSession$Token;Z)Landroid/view/View;'
        current = prefix + 'ZZZ' + end
        variant = prefix + 'Z' + end
        self.assertEqual(current.split()[-1], media_entry(variant + '\n' + current))
        self.assertEqual(variant.split()[-1], media_entry(variant + '\n' + prefix + 'I' + end))
        with self.assertRaises(AssertionError):
            media_entry(variant + '\n' + prefix + end)

    def test_follow_numbered_callbacks(self):
        caller = 'new-instance v3, Lexample/Privacy$showDialog$5;'
        self.assertEqual('example.Privacy$showDialog$5', privacy_worker(caller, 'example.Privacy$showDialog'))
        with self.assertRaises(AssertionError):
            privacy_worker(caller + '\n' + caller.replace('$5', '$6'), 'example.Privacy$showDialog')
        methods = '.method public setFlashlightLevel(I)V\n.method public setFlashlightLevel$3(IZ)V'
        self.assertEqual('setFlashlightLevel$3', torch_operation(methods))
        with self.assertRaises(AssertionError):
            torch_operation(methods + '\n.method public setFlashlightLevel(IZ)V')
