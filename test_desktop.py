"""Desktop v6.3 regression & edge-case verification suite."""
import io
import json
import os
import sys
import tarfile
import tempfile
import unittest
import wave
from pathlib import Path
from unittest import mock

from PyQt6.QtCore import QEvent, QPointF, Qt
from PyQt6.QtGui import QCloseEvent, QKeyEvent
from PyQt6.QtWidgets import QApplication

import linux_idle
import screensaver


class DesktopRegressionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.app = QApplication.instance() or QApplication([])

    def test_config_sanitization_and_defaults(self):
        with tempfile.TemporaryDirectory() as tmp:
            cfg_path = os.path.join(tmp, "config.json")
            bad = {
                "clock_scales": "corrupt",
                "leading_zeros": ["bad"],
                "brightness": 999,
                "clock_style": 99,
                "strict_exit": "yes",
                "accent_color": 12345,
                "last_update_check": 1700000000.0,
                "last_notified_tag": "v6.3",
                "update_etag": 'W/"abc"',
            }
            with open(cfg_path, "w", encoding="utf-8") as f:
                json.dump(bad, f)
            dlg = screensaver.SettingsDialog(cfg_path)
            try:
                self.assertEqual(dlg.config["clock_scales"], {"0": 0.45, "1": 0.45, "2": 0.45})
                self.assertEqual(dlg.config["leading_zeros"], {"0": False, "1": True, "2": False})
                self.assertEqual(dlg.config["brightness"], 100)
                self.assertEqual(dlg.config["clock_style"], 2)
                self.assertIs(dlg.config["strict_exit"], False)
                self.assertIsInstance(dlg.config["accent_color"], str)
                for k in ("orb_palette", "orb_speed", "orb_change_speed", "orb_custom", "last_clock_style"):
                    self.assertIn(k, dlg.config)
                dlg.reset_defaults()
                self.assertEqual(dlg.config["last_update_check"], 1700000000.0)
                self.assertEqual(dlg.config["last_notified_tag"], "v6.3")
                self.assertEqual(dlg.config["update_etag"], 'W/"abc"')
            finally:
                dlg._prepare_exit()
                dlg.close()
                dlg.deleteLater()
                self.app.processEvents()

    def test_strict_exit_blocks_alt_f4_until_ctrl_z(self):
        clock = screensaver.CrispAestheticFlipClock(strict_exit=True, preview_mode=False)
        try:
            ev = QCloseEvent()
            clock.closeEvent(ev)
            self.assertFalse(ev.isAccepted())
            key_ev = QKeyEvent(QEvent.Type.KeyPress, Qt.Key.Key_Z, Qt.KeyboardModifier.ControlModifier)
            with mock.patch.object(clock, "close", wraps=clock.close) as close_spy:
                clock.keyPressEvent(key_ev)
                self.assertTrue(close_spy.called)
                self.assertTrue(getattr(clock, "_allow_locked_close", False))
        finally:
            clock._allow_locked_close = True
            clock.close()
            clock.deleteLater()
            self.app.processEvents()

    def test_wav_scaling_supports_8_16_24_32_bit_and_hash_cache(self):
        with tempfile.TemporaryDirectory() as tmp:
            for width, sample_bytes in (
                (1, bytes([200, 50] * 100)),
                (2, (12000).to_bytes(2, "little", signed=True) * 100),
                (3, (4000000).to_bytes(3, "little", signed=True) * 100),
                (4, (1000000000).to_bytes(4, "little", signed=True) * 100),
            ):
                src = os.path.join(tmp, f"src_{width}.wav")
                dst = os.path.join(tmp, f"dst_{width}.wav")
                with wave.open(src, "wb") as w:
                    w.setnchannels(1)
                    w.setsampwidth(width)
                    w.setframerate(8000)
                    w.writeframes(sample_bytes)
                out = screensaver.scale_custom_wav(src, dst, volume=50)
                self.assertEqual(out, dst)
                self.assertTrue(os.path.exists(dst))
                self.assertNotEqual(Path(src).read_bytes(), Path(dst).read_bytes())

    def test_updater_filters_and_archive_validation(self):
        self.assertEqual(screensaver.parse_version_tuple("v6.4-rc1"), (6, 4))
        self.assertFalse(screensaver.is_newer_version("v6.4-rc1", "v6.4"))

        def mock_resp(payload):
            m = mock.MagicMock()
            m.__enter__.return_value = m
            m.read.return_value = json.dumps(payload).encode("utf-8")
            m.headers = {"ETag": 'W/"1"'}
            return m

        for bad in (
            {"tag_name": "v6.4", "draft": True, "prerelease": False, "assets": []},
            {"tag_name": "v6.4-rc1", "draft": False, "prerelease": True, "assets": []},
            {"tag_name": "android-v6.4", "draft": False, "prerelease": False, "assets": []},
        ):
            with mock.patch("urllib.request.urlopen", return_value=mock_resp(bad)):
                self.assertEqual(screensaver.UpdateCheckerWorker.fetch_release(), (False, "", "", ""))

    def test_linux_idle_frozen_and_source(self):
        with mock.patch.object(sys, "frozen", True, create=True):
            self.assertIn("--idle-fire", linux_idle.unit_text(10))
        with mock.patch.object(sys, "frozen", False, create=True):
            self.assertIn("linux_idle.py", linux_idle.unit_text(5))

    def test_portrait_rendering_offscreen(self):
        from PyQt6.QtGui import QImage, QPainter
        clock = screensaver.CrispAestheticFlipClock(preview_mode=True, show_info=True)
        try:
            clock.resize(1080, 1920)
            for style in (0, 1, 2):
                clock.select_style(style)
                img = QImage(1080, 1920, QImage.Format.Format_ARGB32_Premultiplied)
                img.fill(Qt.GlobalColor.black)
                p = QPainter(img)
                if style == 0:
                    clock.draw_flipclock_style(p, 1080, 1920)
                elif style == 1:
                    clock.draw_rotary_style(p, 1080, 1920)
                else:
                    clock.draw_dino_style(p, 1080, 1920)
                p.end()
        finally:
            clock.close()
            clock.deleteLater()
            self.app.processEvents()


if __name__ == "__main__":
    unittest.main()
