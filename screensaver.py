import sys
import math
from pathlib import Path
import ctypes
import json
import os
import random
import time
import wave
import struct
import subprocess
import tempfile
import zipfile
import shutil
import re
import html
import base64
if sys.platform.startswith("linux"):
    import linux_idle
from PyQt6.QtWidgets import (
    QApplication, QWidget, QDialog, QVBoxLayout, QHBoxLayout, QLabel, 
    QLineEdit, QCheckBox, QPushButton as NativePushButton, QColorDialog, QFormLayout, QSlider, 
    QFileDialog, QStackedWidget, QFrame, QGridLayout, QComboBox, QFontComboBox, 
    QStackedLayout, QGraphicsOpacityEffect, QGraphicsDropShadowEffect, QProgressBar, QMessageBox, QSizePolicy,
    QStyle, QStyleOption, QStyleOptionButton, QStyleOptionSlider, QScrollArea, QButtonGroup
)
from PyQt6.QtCore import (
    Qt, QTimer, QTime, QRectF, QDate, QPointF, QByteArray, QThread,
    pyqtSignal, QPropertyAnimation, QEasingCurve, pyqtProperty,
    QParallelAnimationGroup, QSize, QUrl, QVariantAnimation, QRect, QPoint, QEvent, QObject
)
from PyQt6.QtGui import (
    QPainter, QColor, QCursor, QIntValidator, QFont, QFontMetricsF, QPen, QRadialGradient, QLinearGradient, QPainterPath, 
    QFontDatabase, QPixmap, QImage, QIcon, QBrush, QDesktopServices, QShortcut, QKeySequence, QOpenGLContext, QSurfaceFormat, QRegion
)

try:
    from PyQt6.QtOpenGLWidgets import QOpenGLWidget
except ImportError:
    QOpenGLWidget = None


class QPushButton(NativePushButton):
    """Keep native button behavior; smooth QSS outlines at the display's DPR."""
    def paintEvent(self, event):
        option = QStyleOptionButton()
        self.initStyleOption(option)
        dpr = self.devicePixelRatioF()
        key = (self.width(), self.height(), dpr, option.state.value,
               option.features.value, option.palette.cacheKey(), self.styleSheet(),
               self.property('resetState'), bool(self.property('savedState')), self.property('customAccentColor'))
        if getattr(self, '_bevel_key', None) != key:
            scale = dpr * 2.0
            panel = QImage(math.ceil(self.width()*scale), math.ceil(self.height()*scale),
                           QImage.Format.Format_ARGB32_Premultiplied)
            panel.setDevicePixelRatio(scale)
            panel.fill(Qt.GlobalColor.transparent)
            p = QPainter(panel)
            p.setRenderHint(QPainter.RenderHint.Antialiasing)
            if hasattr(self, '_material_surface'):
                primary, text_action, radius = self._material_surface
                enabled = self.isEnabled()
                hover = bool(option.state & QStyle.StateFlag.State_MouseOver)
                pressed = bool(option.state & QStyle.StateFlag.State_Sunken)
                fill = QColor(MATERIAL['primary']) if primary else QColor(255,255,255,0 if text_action else 14)
                if hover:
                    fill = QColor('#A6B8CC') if primary else QColor(255,255,255,28)
                if pressed:
                    fill = QColor('#7E90A4') if primary else QColor(255,255,255,43)
                if not enabled:
                    fill.setAlpha(20)
                border = QColor(255,255,255,0 if primary or text_action else 61)
                pen_w = 1.0
                if self.hasFocus() and self.testAttribute(Qt.WidgetAttribute.WA_KeyboardFocusChange):
                    border = QColor('#DCE5EE')
                reset_state = self.property('resetState')
                saved_state = bool(self.property('savedState'))
                custom_accent = self.property('customAccentColor')
                if reset_state == 1:
                    fill = QColor('#841E26')
                elif saved_state:
                    fill = QColor(36, 74, 60) if hover else QColor(24, 52, 42)
                    border = QColor(110, 231, 183, 130 if hover else 95)
                elif text_action and hover:
                    fill = QColor('#FFB4AB')
                elif custom_accent and QColor(str(custom_accent)).isValid():
                    accent_col = QColor(str(custom_accent))
                    fill = QColor(accent_col.red(), accent_col.green(), accent_col.blue(), 72 if pressed else 56 if hover else 36)
                    border = QColor(accent_col.red(), accent_col.green(), accent_col.blue(), 225)
                    pen_w = 1.4
                p.setPen(QPen(border, pen_w))
                p.setBrush(fill)
                p.drawRoundedRect(QRectF(self.rect()).adjusted(1,1,-1,-1), radius, radius)
            else:
                self.style().drawControl(QStyle.ControlElement.CE_PushButtonBevel, option, p, self)
            p.end()
            self._bevel_key, self._bevel_image = key, panel
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform)
        painter.drawImage(QRectF(self.rect()), self._bevel_image)
        painter.setRenderHint(QPainter.RenderHint.TextAntialiasing)
        if self.objectName() == 'closeIconBtn':
            center = QRectF(self.rect()).center()
            pen = QPen(QColor('#FFFFFF' if self.underMouse() else '#DCE5EE'), 1.6)
            pen.setCapStyle(Qt.PenCapStyle.RoundCap)
            painter.setPen(pen)
            painter.drawLine(center + QPointF(-6, -6), center + QPointF(6, 6))
            painter.drawLine(center + QPointF(6, -6), center + QPointF(-6, 6))
        elif not self.icon().isNull() and self.text():
            label = self.text()
            fm = self.fontMetrics()
            tight = fm.tightBoundingRect(label)
            glyph_w = tight.width() if tight.width() > 0 else fm.horizontalAdvance(label)
            left_bearing = tight.left() if tight.width() > 0 else 0
            gap = 6 if self.width() <= 64 else 7
            size = self.iconSize()
            start_x = (self.width() - (size.width() + gap + glyph_w)) / 2.0
            icon_rect = QRect(round(start_x), round((self.height() - size.height()) / 2.0), size.width(), size.height())
            color = option.palette.buttonText().color()
            if self.text() in ('Reset Defaults', 'Are you Sure?', 'Resetted!'):
                if self.property('resetState') == 1:
                    color = QColor('#FFFFFF')
                elif option.state & QStyle.StateFlag.State_MouseOver:
                    color = QColor('#401018')
                tint_key = (self.icon().cacheKey(), size.width(), size.height(), dpr, color.rgba())
                if getattr(self, '_reset_tint_key', None) != tint_key:
                    pixmap = self.icon().pixmap(size, dpr)
                    tint = QPainter(pixmap)
                    tint.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceIn)
                    tint.fillRect(pixmap.rect(), color)
                    tint.end()
                    self._reset_tint_key, self._reset_pixmap = tint_key, pixmap
                painter.drawPixmap(icon_rect, self._reset_pixmap)
            else:
                self.icon().paint(painter, icon_rect, Qt.AlignmentFlag.AlignCenter,
                                  QIcon.Mode.Normal if self.isEnabled() else QIcon.Mode.Disabled)
            painter.setPen(color)
            baseline_y = self.height() / 2.0 + fm.capHeight() / 2.0
            painter.drawText(QPointF(start_x + size.width() + gap - left_bearing, baseline_y), label)
        else:
            self.style().drawControl(QStyle.ControlElement.CE_PushButtonLabel, option, painter, self)
        painter.end()

    def changeEvent(self, event):
        self._bevel_key = None
        super().changeEvent(event)


def clock_gpu_available():
    app=QApplication.instance()
    if QOpenGLWidget is None or app is None or app.platformName()!='windows':return False
    if not hasattr(app,'_clock_gl_available'):
        context=QOpenGLContext()
        app._clock_gl_available=bool(context.create())
    return app._clock_gl_available


class ClockGLSurface(QOpenGLWidget if QOpenGLWidget is not None else QWidget):
    """Accelerate the existing QPainter canvas; settings remain native widgets."""
    def __init__(self,clock):
        super().__init__(clock)
        self.clock=clock
        if clock.studio_mode:
            # Keep the completed canvas available when Windows recomposes the Studio overlays.
            self.setUpdateBehavior(QOpenGLWidget.UpdateBehavior.PartialUpdate)
        self.paint_count=0
        self.last_frame_ms=0
        self.engine_name='pending'
        format=QSurfaceFormat()
        format.setAlphaBufferSize(8)
        format.setDepthBufferSize(0)
        format.setStencilBufferSize(8)
        format.setSamples(4)
        # QOpenGLWidget is composited by Qt/DWM; avoid an additional blocking swap wait.
        format.setSwapInterval(0)
        self.setFormat(format)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,True)
        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.setGeometry(clock.rect())
        self.show()
        QTimer.singleShot(500,self.check_context)
    def check_context(self):
        if not self.isValid():
            self.hide()
            self.clock._gpu_surface=None
            self.clock.update()
            self.deleteLater()
    def paintGL(self):
        start=time.perf_counter()
        painter=QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        painter.setRenderHint(QPainter.RenderHint.TextAntialiasing)
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform)
        self.engine_name=painter.paintEngine().type().name
        # QOpenGLWidget's framebuffer contents outside a clip are undefined.
        # Clear every pixel first; remove rounded corners with an AA shape rather
        # than a stencil clip, whose boundary can leave hard/dirty pixels.
        if self.clock.preview_mode:
            painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_Source)
            painter.fillRect(QRectF(-1, -1, self.width()+2, self.height()+2), Qt.GlobalColor.transparent)
            painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceOver)
        self.clock.render_clock_canvas(painter,self.width(),self.height(),clip_preview=False)
        if self.clock.preview_mode:
            outside = QPainterPath()
            outside.addRect(QRectF(self.rect()))
            inside = QPainterPath()
            inside.addRoundedRect(QRectF(self.rect()), 12, 12)
            painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_DestinationOut)
            painter.fillPath(outside.subtracted(inside), QColor('white'))
        painter.end()
        self.last_frame_ms=(time.perf_counter()-start)*1000
        self.paint_count+=1
        if hasattr(self,'benchmark_samples'):self.benchmark_samples.append(self.last_frame_ms)


class DisplayPositionAnimation(QObject):
    """Elapsed-time drawer easing paced to the actual window's display."""
    finished = pyqtSignal()
    def __init__(self, widget, property_name, parent):
        super().__init__(parent)
        self.widget = widget
        self.property_name = property_name
        self._duration = 260
        self._curve = QEasingCurve(QEasingCurve.Type.OutQuart)
        self._start = QPoint(); self._end = QPoint(); self._running = False
        self._timer = QTimer(self)
        self._timer.setSingleShot(True)
        self._timer.setTimerType(Qt.TimerType.PreciseTimer)
        self._timer.timeout.connect(self._tick)
    def setDuration(self, duration):self._duration = duration
    def setEasingCurve(self, curve):self._curve = QEasingCurve(curve)
    def setStartValue(self, point):self._start = int(point) if self.property_name == b'capsuleWidth' else QPoint(point)
    def setEndValue(self, point):self._end = int(point) if self.property_name == b'capsuleWidth' else QPoint(point)
    def endValue(self):return self._end if self.property_name == b'capsuleWidth' else QPoint(self._end)
    def state(self):return QPropertyAnimation.State.Running if self._running else QPropertyAnimation.State.Stopped
    def stop(self):self._timer.stop();self._running = False
    def start(self):
        self.stop();self._running = True;self._started = time.perf_counter();self._frame = 0
        hz = self.widget.screen().refreshRate() if self.widget.screen() else 60
        self._period = 1/max(60,min(360,hz or 60))
        self._tick()
    def _tick(self):
        if not self._running:return
        elapsed = time.perf_counter()-self._started
        progress = min(1,elapsed/(self._duration/1000))
        eased = self._curve.valueForProgress(progress)
        previous = self.widget.geometry()
        if self.property_name == b'capsuleWidth':
            self.widget.set_capsule_width(round(self._start+(self._end-self._start)*eased))
        else:
            self.widget.move(round(self._start.x()+(self._end.x()-self._start.x())*eased),round(self._start.y()+(self._end.y()-self._start.y())*eased))
        parent = self.widget.parentWidget()
        if parent is not None:
            parent.update(previous.united(self.widget.geometry()).adjusted(-2,-2,2,2))
        if progress >= 1:
            self.stop();self.finished.emit();return
        self._frame = max(self._frame+1,int(elapsed/self._period)+1)
        remaining = self._started+self._frame*self._period-time.perf_counter()
        self._timer.start(max(1,round(remaining*1000)))


def save_demo_capture(widget,path):
    """QA-only: QWidget.grab does not reliably include OpenGL child buffers."""
    clock=getattr(widget,'preview',None) or getattr(widget,'clock',None)
    surface=getattr(clock,'_gpu_surface',None) if clock is not None else None
    if surface is None or not surface.isValid():
        widget.grab().save(path);return
    framebuffer=surface.grabFramebuffer()
    if hasattr(widget,'preview'):
        image=widget.grab().toImage()
        painter=QPainter(image)
        point=surface.mapTo(widget,QPoint(0,0))
        target=QRectF(point.x(),point.y(),surface.width(),surface.height())
        painter.fillRect(target,QColor('#121212'))
        painter.drawImage(target,framebuffer)
        painter.end()
    else:
        image=framebuffer.copy()
        image.setDevicePixelRatio(surface.devicePixelRatioF())
        painter=QPainter(image)
        for child in widget.children():
            if isinstance(child,QWidget) and child is not clock and child.isVisible():
                painter.drawPixmap(child.pos(),child.grab())
        painter.end()
    image.save(path)


MATERIAL = {'primary': '#92A4B8', 'on_primary': '#15202B', 'track': '#424A53', 'outline': '#84909D', 'text': '#E5E5E5'}

def action_icon(text, color):
    choices = {'apply': 'apply-twotone', 'saved': 'saved-twotone', 'github':'github-twotone', 'test':'play-twotone',
               'custom':'paint-drop-twotone', 'install':'download-twotone',
               'download':'download-twotone', 'close':'close', 'exit':'close',
               'reset':'backup-restore', 'update':'backup-restore'}
    name = next((icon for word, icon in choices.items() if word in text.lower()), None)
    return QIcon(os.path.join(os.path.dirname(__file__), 'ui-assets', name+'.svg')) if name else QIcon()


def load_ui_font():
    app = QApplication.instance()
    if not hasattr(app, '_sans_flex_id'):
        app._sans_flex_id = QFontDatabase.addApplicationFont(os.path.join(os.path.dirname(__file__), 'ui-assets', 'GoogleSansFlex.ttf'))


def load_clock_font():
    app = QApplication.instance()
    if not hasattr(app, '_bungee_id'):
        app._bungee_id = QFontDatabase.addApplicationFont(str(Path(__file__).with_name('Bungee-Regular.ttf')))


def about_artwork(text):
    if sys.platform.startswith("linux"):
        for emoji, asset in (("👋", "wave"), ("😊", "smile")):
            path = Path(__file__).resolve().parent / "ui-assets" / (asset + ".svg")
            url = QUrl.fromLocalFile(str(path)).toString(QUrl.ComponentFormattingOption.FullyEncoded)
            text = text.replace(emoji, f'<img src="{url}" alt="{emoji}" width="15" height="15" valign="middle">')
    return text


def polish_controls(root, accent):
    """Shared desktop control treatment; no additional widgets or effects."""
    ink, hover, pressed = get_color_variants(accent)
    for label in root.findChildren(QLabel):
        if label.objectName() in ('versionBadge', 'modeBadgeLabel', 'temperatureUnitLabel') or root.__class__.__name__ == 'AboutDialog':
            continue
        text = label.text()
        size = 18 if text == 'Dinoscreener' else 13 if text in ('Appearance', 'Behavior', 'Flip Clock', 'Rotary Clock', 'Dino Runner', 'Ambient Mode') else 11
        label.setStyleSheet(label.styleSheet() + f"; font-family: 'Google Sans Flex'; font-size: {size}px; background: transparent;")
    for widget in root.findChildren(QWidget):
        if isinstance(widget, (QSlider, QComboBox, QCheckBox)):
            widget.setFocusPolicy(Qt.FocusPolicy.StrongFocus)
    for slider in root.findChildren(QSlider):
        slider._accent = MATERIAL['primary']
        slider.setStyleSheet(f"""
            QSlider {{ background: transparent; min-height: 26px; }}
            QSlider::groove:horizontal {{ background: rgba(255,255,255,0.14); height: 4px; border-radius: 2px; }}
            QSlider::sub-page:horizontal {{ background: {accent}; border-radius: 2px; }}
            QSlider::handle:horizontal {{ background: #F2F2F2; border: 2px solid {accent}; width: 16px; height: 16px; margin: -6px 0; border-radius: 9px; }}
            QSlider::handle:horizontal:hover, QSlider::handle:horizontal:focus {{ border-color: #FFFFFF; background: #FFFFFF; }}
        """)
    for combo in root.findChildren(QComboBox):
        is_chime = combo.objectName() == "chimeSoundCombo"
        combo.setMinimumContentsLength(15 if is_chime else 10)
        combo.setSizeAdjustPolicy(QComboBox.SizeAdjustPolicy.AdjustToMinimumContentsLengthWithIcon)
        pad_l, pad_r, drop_w = (7, 1, 15) if is_chime else (10, 24, 20)
        combo.setStyleSheet(f"""
            QComboBox {{ background: rgba(255,255,255,0.055); color: #E8E8E8; border: 1px solid rgba(255,255,255,0.17); border-radius: 8px; padding: 4px {pad_r}px 4px {pad_l}px; font: 11px 'Google Sans Flex'; min-height: 22px; }}
            QComboBox:hover {{ background: rgba(255,255,255,0.09); border-color: rgba(255,255,255,0.32); }}
            QComboBox:focus {{ border-color: #8495A8; }}
            QComboBox:disabled {{ color: #737373; background: rgba(255,255,255,0.025); border-color: rgba(255,255,255,0.08); }}
            QComboBox::down-arrow:disabled {{ image: none; }}
            QComboBox::drop-down {{ width: {drop_w}px; border: none; }}
            QComboBox::down-arrow {{ image: url("{get_or_create_chevron_icon()}"); width: 10px; height: 10px; }}
            QComboBox QAbstractItemView {{ background: #242424; color: #F2F2F2; selection-background-color: {accent}; selection-color: {ink}; border: 1px solid #555555; padding: 6px; }}
        """)
    excluded = set(getattr(getattr(root, 'mode_capsule', None), 'mode_buttons', []))
    for button in root.findChildren(QPushButton):
        if button in excluded or isinstance(button, ColorSwatch) or button.objectName() in ("orbSpeedSegment", "updateBadgeBtn"):
            continue
        button_accent = MATERIAL['primary']
        ink, hover, pressed = get_color_variants(button_accent)
        primary = button.text() == 'Apply' 
        destructive = 'Reset' in button.text()
        icon = action_icon(button.text(), ink if primary else MATERIAL['primary'])
        if not icon.isNull():
            button.setIcon(icon)
            button.setIconSize(QSize(16, 16))
        if button.minimumHeight() < 28 <= button.maximumHeight():
            button.setMinimumHeight(28)
        radius = 8
        button._material_surface = (primary, destructive, radius)
        button.setStyleSheet(f"""
            QPushButton {{ background: {button_accent if primary else 'transparent' if destructive else 'rgba(255,255,255,0.055)'}; color: {ink if primary else '#92A4B8'}; border: 1px solid {'transparent' if primary or destructive else 'rgba(255,255,255,0.24)'}; border-radius: {radius}px; font: {'600' if primary else '500'} 11px 'Google Sans Flex'; padding: 5px 10px; }}
            QPushButton:hover {{ background: {hover if primary else 'rgba(255,255,255,0.11)'}; color: {ink if primary else '#FFFFFF'}; border-color: rgba(255,255,255,0.30); }}
            QPushButton:pressed {{ background: {pressed if primary else 'rgba(255,255,255,0.17)'}; }}
            QPushButton:focus {{ border: 1px solid #FFFFFF; }}
            QPushButton:disabled {{ color: #777777; background: rgba(255,255,255,0.025); border-color: rgba(255,255,255,0.06); }}
        """)
        if button.width() <= 40 or button.objectName() == 'closeIconBtn':
            button.setStyleSheet(button.styleSheet() + ' QPushButton { padding: 0px; }')
        if not button.accessibleName():
            button.setAccessibleName(button.text() or button.toolTip())
    for check in root.findChildren(VectorCheckBox):
        check.setStyleSheet("QCheckBox { background: transparent; spacing: 9px; font: 11px 'Google Sans Flex'; min-height: 28px; } QCheckBox::indicator { width: 32px; height: 20px; }")


class StudioSlider(QSlider):
    """Paint at the screen's pixel ratio while preserving Qt input semantics."""
    def paintEvent(self, event):
        option = QStyleOptionSlider()
        self.initStyleOption(option)
        handle = self.style().subControlRect(QStyle.ComplexControl.CC_Slider, option, QStyle.SubControl.SC_SliderHandle, self)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        accent = QColor(getattr(self, '_accent', '#B8B8B8'))
        y = self.height() / 2
        left, right = 9.0, self.width()-9.0
        x = max(left, min(right, handle.center().x()))
        if not self.isEnabled():
            painter.setOpacity(0.38)
        painter.setPen(QPen(QColor(MATERIAL['track']),8,Qt.PenStyle.SolidLine,Qt.PenCapStyle.RoundCap))
        painter.drawLine(QPointF(left,y),QPointF(right,y))
        painter.setPen(QPen(accent,8,Qt.PenStyle.SolidLine,Qt.PenCapStyle.RoundCap))
        start = right if option.upsideDown else left
        painter.drawLine(QPointF(start,y),QPointF(x,y))
        if self.hasFocus() or self.isSliderDown():
            painter.setPen(Qt.PenStyle.NoPen)
            painter.setBrush(QColor(146,164,184,40))
            painter.drawEllipse(QPointF(x,y),12,12)
        painter.setPen(QPen(QColor('#19191F'),8,Qt.PenStyle.SolidLine,Qt.PenCapStyle.RoundCap))
        painter.drawLine(QPointF(x,y-8),QPointF(x,y+8))
        painter.setPen(QPen(accent,4,Qt.PenStyle.SolidLine,Qt.PenCapStyle.RoundCap))
        painter.drawLine(QPointF(x,y-9),QPointF(x,y+9))
        painter.end()


class ColorSwatch(QPushButton):
    def __init__(self, color):
        super().__init__()
        self.color = QColor(color)
        self.setCheckable(True)
        self.setFocusPolicy(Qt.FocusPolicy.StrongFocus)
        self._ring_anim = QVariantAnimation(self)
        self._ring_anim.setDuration(150)
        self._ring_anim.setEasingCurve(QEasingCurve.Type.OutBack)
        self._ring_anim.valueChanged.connect(lambda _: self.update())
        self.toggled.connect(self._animate_ring)

    def _animate_ring(self, checked):
        self._ring_anim.stop()
        if self.isVisible():
            self._ring_anim.setStartValue(0.0 if checked else 1.0)
            self._ring_anim.setEndValue(1.0 if checked else 0.0)
            self._ring_anim.start()
        else:
            self.update()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        center = QRectF(self.rect()).center()
        ring_radius = min(self.width(), self.height()) / 2 - 2.25
        running = self._ring_anim.state() == QVariantAnimation.State.Running
        ring_anim_val = float(self._ring_anim.currentValue()) if running else 0.0
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(self.color)
        dot_r = 7.0 + (0.5 * ring_anim_val if running else 0.45 if self.underMouse() and not self.isChecked() else 0.0)
        painter.drawEllipse(center, dot_r, dot_r)
        painter.setBrush(Qt.BrushStyle.NoBrush)
        if self.isChecked():
            progress = ring_anim_val if running else 1.0
            r = ring_radius * (0.82 + 0.18 * progress)
            col = QColor('#FFFFFF')
            col.setAlpha(int(240 * max(0.0, min(1.0, progress))))
            painter.setPen(QPen(col, 1.75))
            painter.drawEllipse(center, r, r)
        elif self.hasFocus():
            painter.setPen(QPen(QColor('#DCE5EE'), 1.5))
            painter.drawEllipse(center, ring_radius, ring_radius)
        elif self.underMouse():
            painter.setPen(QPen(QColor(255, 255, 255, 130), 1.2))
            painter.drawEllipse(center, ring_radius, ring_radius)
        painter.end()


class VectorCheckBox(QCheckBox):
    """Native checkbox semantics with a device-resolution vector indicator."""
    def __init__(self, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self._accent = QColor("#D0D0D0")

        self.slide = QVariantAnimation(self)
        self.slide.setEasingCurve(QEasingCurve.Type.InOutCubic)
        self.slide.valueChanged.connect(lambda _: self.update())
        self.toggled.connect(self.animate_thumb)

    def animate_thumb(self, checked):
        target = float(checked)
        start = self.slide.currentValue() if self.slide.state() == QVariantAnimation.State.Running else 1.0 - target
        self.slide.stop()
        if self.isVisible() and start != target:
            self.slide.setDuration(max(60, round(155 * abs(target - start))))
            self.slide.setStartValue(start)
            self.slide.setEndValue(target)
            self.slide.start()

    def hitButton(self, point):
        return self.rect().contains(point)

    def paintEvent(self, event):
        option = QStyleOptionButton()
        self.initStyleOption(option)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        rect = QRectF(self.style().subElementRect(QStyle.SubElement.SE_CheckBoxIndicator, option, self)).adjusted(1, 1, -1, -1)
        label_rect = self.rect().adjusted(int(rect.right()) + 9, 0, 0, 0)
        painter.setFont(self.font())
        painter.setPen(QColor('#E5E5E5') if self.isEnabled() else QColor('#777777'))
        painter.drawText(label_rect, Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, self.text())
        if not self.isEnabled():
            painter.setOpacity(0.38)
        checked = self.isChecked()
        progress = float(checked)
        if self.slide.state() == QVariantAnimation.State.Running and self.slide.endValue() == progress:
            progress = self.slide.currentValue()
        def tint(off, on):
            a, b = QColor(off), QColor(on)
            return QColor.fromRgbF(*(x + (y-x)*progress for x, y in zip(a.getRgbF(), b.getRgbF())))
        painter.setPen(Qt.PenStyle.NoPen if not self.isEnabled() and checked else QPen(tint(MATERIAL['outline'], '#C3D0E1'), 1.4))
        painter.setBrush(tint('#303840', '#C3D0E1'))
        painter.drawRoundedRect(rect, rect.height()/2, rect.height()/2)
        radius = 5.0 + 1.5 * progress
        center = QPointF(rect.left() + 9 + (rect.width()-18)*progress, rect.center().y())
        if self.isEnabled() and (self.underMouse() or self.hasFocus()):
            painter.setPen(Qt.PenStyle.NoPen)
            painter.setBrush(QColor(146,164,184,45))
            painter.drawEllipse(center,11,11)
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(tint('#C6CDD4', MATERIAL['on_primary']))
        painter.drawEllipse(center,radius,radius)
        if self.hasFocus() and self.testAttribute(Qt.WidgetAttribute.WA_KeyboardFocusChange):
            painter.setBrush(Qt.BrushStyle.NoBrush)
            painter.setPen(QPen(QColor('#DCE5EE'),1))
            painter.drawRoundedRect(rect.adjusted(2,2,-2,-2),7,7)
        painter.end()


class LockExitSwitch(VectorCheckBox):
    def nextCheckState(self):
        if self.isChecked():
            self.setChecked(False)
            return
        bubble = LockNotice(self)
        if bubble.exec() == QDialog.DialogCode.Accepted:
            self.setChecked(True)
        bubble.deleteLater()


class PercentageField(QLineEdit):
    def __init__(self, slider: QSlider, name: str):
        super().__init__()
        self.slider = slider
        self.setAccessibleName(name + " percentage")
        self.setToolTip("Enter a percentage. Enter to confirm, Esc to cancel.")
        self.setAlignment(Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter)
        self.setFixedSize(45, 23)
        self.setValidator(QIntValidator(0, 999, self))
        self.setStyleSheet("""
            QLineEdit { background: transparent; color: #D0D0D0; border: 1px solid transparent;
                border-radius: 5px; padding: 0 3px; font: 600 11px 'Google Sans Flex'; }
            QLineEdit:hover { border-color: #535A63; }
            QLineEdit:focus { background: #24292E; border-color: #92A4B8; }
            QLineEdit:disabled { color: #858585; }
        """)
        self.setText(f"{slider.value()}%")

    def focusInEvent(self, event):
        super().focusInEvent(event)
        self.setText(str(self.slider.value()))
        self.selectAll()

    def mousePressEvent(self, event):
        super().mousePressEvent(event)
        self.setFocus(Qt.FocusReason.MouseFocusReason)
        self.selectAll()

    def commit(self):
        raw = self.text()
        if raw.isdecimal():
            self.slider.setValue(min(self.slider.maximum(), max(self.slider.minimum(), int(raw))))
        self.setText(f"{self.slider.value()}%")

    def focusOutEvent(self, event):
        self.commit()
        super().focusOutEvent(event)

    def keyPressEvent(self, event):
        if event.key() in (Qt.Key.Key_Return, Qt.Key.Key_Enter, Qt.Key.Key_Escape):
            if event.key() == Qt.Key.Key_Escape:
                self.setText(str(self.slider.value()))
            self.clearFocus()
            event.accept()
            return
        super().keyPressEvent(event)


class ModeArrowKey(QLabel):
    def __init__(self, up: bool):
        super().__init__()
        self.up = up
        self.setAccessibleName("Up arrow" if up else "Down arrow")
        self.setFixedSize(22, 20)

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        painter.setBrush(QColor("#24282C"))
        painter.setPen(QPen(QColor("#535A63"), 1))
        painter.drawRoundedRect(QRectF(0.5, 0.5, self.width()-1, self.height()-1), 5, 5)
        painter.translate(self.width()/2, self.height()/2)
        if not self.up:
            painter.rotate(180)
        painter.setPen(QPen(QColor("#C3D0E1"), 1.5, Qt.PenStyle.SolidLine,
                            Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
        painter.setBrush(Qt.BrushStyle.NoBrush)
        arrow = QPainterPath(QPointF(-3.3, -0.3))
        arrow.lineTo(0, -3.6)
        arrow.lineTo(3.3, -0.3)
        arrow.moveTo(0, -3.6)
        arrow.lineTo(0, 3.6)
        painter.drawPath(arrow)
        painter.end()


def shortcut_keycap(text: str) -> QLabel:
    key = QLabel(text)
    key.setAlignment(Qt.AlignmentFlag.AlignCenter)
    key.setStyleSheet("color: #C3D0E1; border: 1px solid #535A63; border-radius: 4px;")
    key.setFixedSize(max(21, key.fontMetrics().horizontalAdvance(text) + 10), 20)
    return key


class LockConfirmButton(QPushButton):
    def paintEvent(self, event):
        super().paintEvent(event)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        painter.translate(QRectF(self.rect()).center())
        painter.setPen(QPen(QColor("#EDF2F6"), 1.7, Qt.PenStyle.SolidLine,
                            Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
        mark = QPainterPath(QPointF(-5, 0))
        mark.lineTo(-1.5, 3.5)
        mark.lineTo(5, -3.5)
        painter.drawPath(mark)


class LockNotice(QDialog):

    def __init__(self, switch):
        super().__init__(switch.window(), Qt.WindowType.Dialog | Qt.WindowType.FramelessWindowHint)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)
        self.setAccessibleName("Confirm Lock on exit")
        self.setStyleSheet("QDialog { background: transparent; } QLabel { background: transparent; color: #EAF0F5; }")
        area = switch.screen().availableGeometry()
        self.setGeometry(area)
        self.bubble = LockNoticeBubble(self, switch, area)
        self.bubble.confirm.setFocus()
        self._fade_anim = QVariantAnimation(self)
        self._fade_anim.setDuration(140)
        self._fade_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._fade_anim.setStartValue(0.0)
        self._fade_anim.setEndValue(1.0)
        self._fade_anim.valueChanged.connect(lambda v: self.setWindowOpacity(float(v)))

    def showEvent(self, event):
        super().showEvent(event)
        self.setWindowOpacity(0.0)
        self._fade_anim.stop()
        self._fade_anim.start()

    def paintEvent(self, event):
        # Windows passes clicks through fully transparent pixels of layered windows.
        painter = QPainter(self)
        painter.fillRect(event.rect(), QColor(0, 0, 0, 1))

    def mousePressEvent(self, event):
        if not self.bubble.geometry().contains(event.position().toPoint()):
            self.bubble.pulse.stop()
            self.bubble.pulse.start()
        event.accept()


class LockNoticeBubble(QWidget):
    def __init__(self, dialog, switch, area):
        super().__init__(dialog)
        self.anchor = switch.mapToGlobal(QPoint(16, switch.height()//2))
        self.above = self.anchor.y()-area.top() > 150
        row = QHBoxLayout(self)
        row.setContentsMargins(14, 12 if self.above else 22, 10, 22 if self.above else 12)
        row.setSpacing(10)
        copy = QVBoxLayout()
        copy.setSpacing(5)
        heading = QLabel("Lock on exit")
        heading.setStyleSheet("font: 600 14px 'Google Sans Flex'; color: #EDF2F6;")
        copy.addWidget(heading)
        label = QLabel("While the screensaver is active,")
        label.setStyleSheet("font: 13px 'Google Sans Flex'; color: #D4DFE8;")
        copy.addWidget(label)
        shortcut = QHBoxLayout()
        shortcut.setSpacing(5)
        for text in ("press", "Ctrl", "+", "Z", "to exit."):
            item = QLabel(text)
            item.setAlignment(Qt.AlignmentFlag.AlignCenter)
            if text in ("Ctrl", "Z"):
                item.setFixedSize(34 if text == "Ctrl" else 24, 23)
                item.setStyleSheet("font: 600 12px 'Google Sans Flex'; color: #D4DFE8; background: #293139;"
                                   "border: 1px solid #53606B; border-radius: 5px; padding: 0;")
            else:
                item.setStyleSheet("font: 13px 'Google Sans Flex'; color: #D4DFE8;")
            shortcut.addWidget(item, 0, Qt.AlignmentFlag.AlignVCenter)
        shortcut.addStretch()
        copy.addLayout(shortcut)
        row.addLayout(copy)
        close = QPushButton("×")
        close.setAccessibleName("Cancel Lock on exit")
        close.setToolTip("Cancel")
        close.setAutoDefault(False)
        close.clicked.connect(dialog.reject)
        self.confirm = LockConfirmButton()
        self.confirm.setAccessibleName("Enable Lock on exit")
        self.confirm.setToolTip("Enable Lock on exit")
        self.confirm.clicked.connect(dialog.accept)
        self.confirm.setDefault(True)
        actions = QVBoxLayout()
        actions.setSpacing(5)
        for button in (close, self.confirm):
            button.setFixedSize(26, 26)
            button.setStyleSheet("QPushButton { background: #313A42; color: #EDF2F6; border: 1px solid #677581; border-radius: 7px; font-size: 16px; padding: 0; }"
                                 "QPushButton:hover, QPushButton:focus { border-color: #C3D0E1; }")
            actions.addWidget(button)
        actions.addStretch()
        row.addLayout(actions)
        self.setFixedSize(row.sizeHint())
        x = min(max(area.left(), self.anchor.x()-36), area.right()-self.width()+1)
        y = self.anchor.y()-switch.height()//2-self.height() if self.above else self.anchor.y()+switch.height()//2
        self.tip = max(13,min(self.width()-13,self.anchor.x()-x))
        self.move(x-area.left(), y-area.top())
        self.pulse = QVariantAnimation(self)
        self.pulse.setDuration(600)
        self.pulse.setStartValue(0.0)
        self.pulse.setKeyValueAt(0.45,1.0)
        self.pulse.setEndValue(0.0)
        self.pulse.valueChanged.connect(lambda _: self.update())
        self.pulse.start()

    def paintEvent(self,event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        top = 1 if self.above else 11
        bottom = self.height()-(11 if self.above else 1)
        body = QPainterPath()
        body.addRoundedRect(QRectF(1,top,self.width()-2,bottom-top),10,10)
        side = bottom if self.above else top
        arrow = QPainterPath()
        arrow.moveTo(self.tip-8,side)
        arrow.lineTo(self.tip,side+(9 if self.above else -9))
        arrow.lineTo(self.tip+8,side)
        arrow.closeSubpath()
        p.setBrush(QColor('#222930'))
        p.setPen(QPen(QColor('#92A4B8').lighter(100+round(35*(self.pulse.currentValue() or 0))),1.25))
        p.drawPath(body.united(arrow))
        p.end()


APP_VERSION = "v6.3"
APP_NAME = "Dinoscreener"
APP_AUTHOR = "Kushal Arvind"
APP_GITHUB_REPO = "kushalarvindo/dinoscreener"
APP_GITHUB_URL = "https://github.com/kushalarvindo/dinoscreener"

SPRITE_B64 = 'iVBORw0KGgoAAAANSUhEUgAABNEAAABECAAAAACKI/xBAAAAAnRSTlMAAHaTzTgAAAoOSURBVHgB7J1bdqS4FkSDu7gPTYSh2AOATw1Pn6kBVA2FieiTrlesq6po8lgt0pj02b06E58HlRhXOCQBBcdxHMdxHOfDMeA7BfcIOI4VwISDKQhvK0O4H9iAobeFZSx8WIK0dqz4ztQRg1XdECNfX/CTGUDmNjJDP6MzuMnKKsQ0Y+Amyxnirurmx1KghAvWXoARAErEPUpAB/KzvK6YcAIl8lD2AtsCbENPS1XGwqMTSnvHhNOYgBV3mKlklKDqPUshMUIzsuzlOXFGW9AQS0C/lv/QMWrahOMoiKZL41HyUCRAdcKyDR0tVRkLD0+oV7Q7yLofm6w6rKbdrmNUL6NOyapMtGcUuixZ2WSHbsl+M97BoUX8TrpyrfGbJJ+saBQ0W9I6jnxF/ZO+4nqo66GQneo325keUjth7bFpX38MO6lbM+ZMaeOYETISzYzN9Wiy7shuyj4dI96JSQXuOMSlWcqkgQ2DSlVdUSIbWbVs2vJ41CvadDs0jTE63Y9NWO26r3x9MU3AzDGk1mQWZu2Bht6VaPzEXrl21gjyZRXNPnKFI8+TJnRKLEED24JNpaqqKBGx/C5oWLSlBR0+Pp4J5yM27YVydp8sX4p+SUGe661TuWE5Y78dtcDSX3u+oqWINjLmRm+wTsBUJWpK06pKaXZpJdbmhoH/LcByq6Rq+LMC+7Dl+OFjvzj2ObRJY/tOa1r/uUvDy9d9QaPz4utMP6ZDysxsPeScf3yly6bOfRbcemtPYESvpAn20GSS0efVKOGc4aNQgojj1ZnzvTEnkxqzOVfGllP3y9qnZ0S3pM2mK5jMwQcpiMb1ZVqdkBANl1aCFbBbdOR6Pvwgtjiu9vkx60jrXNpq15E8ywhz/2tbzGQQwQ4b59Zfe7aipVrSEhCP8mZG1UlzZ20tOgw9Hw6hrzCLZiyObqCkVauZFC0OPL8nqUrk/zHN1gopOfkzngH3fv8SQau20jtMQ09VUSmxQUS1OsZSDAWSwKNFq5SylzA6PhFf+Oo4x3m0pEuYKXb4s5WLAAaT1lwfc3Kr6CDZ6JD6hrUCWVhmjHFrzNk17pxWjdGl/Yi9AuBrBqAbusmvGNNCyWpbhvPU82j1aDMi9Q04p8aLaQtiw7plXZ0A7TwDSojO/GsCiAnE6qAGhg45/eAu7csrunGcEUpEN5NsXYDlUY6Mie67UGPTPiiO1xl0vgLYvXt83glmvkux7ke6WdGzz7mKmiSQM2ufmPEoQUv9d2fu3jEazGqc79JUQjRxghoZT9FoiJnjzvbYtDJGOXOcoxUt4hMybAucE3nloJPOSJh5v6cm8gwFWrnn72aj1txnvR+5RrzoXy8kBOAStWBtw/foGvd1NnyX+h2a+LXQUH2XKAFT0uLpi9byzXg2vrzy9Z6eAZmqIUnHoaJ9PlIofwaAYQMWu6XituAE6vWBgifhla/Xp3ClqjpFESRdt5Z+WCIkQ68vHNBAXysZH3CmuufhInRurCagvLk6QNXpbwMDNvouu+Vn/fLeVo3rA084PzAYiwDtzB1jIB3Jmvuc0YqzQRk6W0d8LhIQ9gPkNhSpEGjr2HKW4XyOuznthx/M+8V/W5+7/vRZ9yARQ4L5a18IIBetJbN18/oGYNjRHwyHt6qiJSj9R25zZ55M7Uiq6u3qglDF2KmBCqqTVqhNO0bQSp+gxRJkV9fi68uP/z8TzgYd3tyw9bQOqBUtpmdd9wwlGoGKGzDstMR7LR1EtENp582d1z5jL3yGrc79y83pSsbBZHquNluXZd5DfteKbbhaLc+Ongp1tUslUUvDve1drSPuSFoE2o/8AIL6rspChrbqZkkb0N5yhNa2E3B95Bm2vN+8m/me3lE9WaGp3LbPPDc/u9VZoJFbZ+uoCvaMhAJEDTS2xOO/Tdzp+Xs6C3mG7fXhnXlR4gnx4rXU7dma/FTl0YS29beOjztTx6NOUF2aVrNEe/bZa4m6+nmuEJUAbnFP15xH+/7fHU/FYG6LG+SmVL5bmnFZ/Ho0J4WP4NK4KMCtS7u0p/Bo9ngnXbfWXnVu/DcNdGf9rRgfeab6sWfR1KXZ1Z0kY7+l3rIToQCImiD2U9y4FepFaHm44jpJjDTGlOmfxVbGHMc92nkEW/PrrRSKJiqjF4CiHaqBNqEuLPxDLsGL/+xcvFavbLph6W89TdHCw5wZCW2zXggfe4Sqcc2oBhYYSAc+EY4zGhM5/teid0osBSaaBC3F/vPAjvpxsdDx5Dp1jjsnI7Y+95hT5z+erpZkzB/dpY2wJS0FPfLH0/wsj/AhJS0FJuTaWOPbHWFbN/9VdCUSwtPW5g81j2aMZULDkbtLE+GSBKOCdGiCURtVTXFpp7KCuEtzl3braVVFQ+g/8n6eQil/X24MmjAIe+oYJNqwK2M8uU5mXc8652rXOY6vdZ6NvdyoiXZ1jBqNcC7o0tKVaw2XlltdGs0VUwsYGTpbxwPO1JXcU7gTGLYfrx0tx6tjsW/PsjHd14p2l+YOzXGPdirBDAwdLe9sAf54IEh86zLA2qQj64SGYp9EM674Dk9Rqy4tY58B2MRqVRZOIr2t44FnymfRzlyJSOHBLg2rOzSnn5vxjI3O1hHXxyVNb8zqt2mNi6OrGzR9egPfH1QLREQgFSDs17Ky/zOoS+O7wVJNfN1axjh108L93G8dH3umelx7gGMTCuLbbfJEQZEYha6KGTbN9l2r+zNn2xkwLnzorNWqsLVP0eaGXMZ74pLWDNXLL0N7+GRnAmdqwgNqE4O7tQkREQmp+zMoudWlATcMaIRN28ErA5nv9pF/6PtEnak/1r8H53lRR6bcfuYe0DrCcZxL3vdk19PHBZQz73u6AT0ODZWGbTAY33Ud0nEcZ3hg64gmZjiO81YiCkK1dXytBauO/wwzsmxBqc3VIhP6DVNw5FhFywDS24/cKeHRCdLfoTiO3zMw58+uYUX/HYD2BLETinY4Z5Bk6+jaFo79DFm3LG4Q+pr6r97I5pH7pRsllgiQUEJ7QsSRCdN2aYfjuEczNDnollPLSKm/7EhQ6pgQ2yUKpx3OaQTZOra2gf7P0M/Q3+ScTJlLX6KgECb49h02lFLudPzVzn0lNQwEURQdrfGuc9anX34AIzk21c/xHjLYCo/JU2W1kLTm/7BeP7kkSZIkZbj0JhHZgDdAg5UeAA6f9f8Ar//eMZqUxs8ggs7BhAEarPQAsPm+hwFus4SnG6Mx3pI0xwEX/syoMMDteO0x17QlCd5m/CbX0STs9m3RDggXBLpKWv5S83eSF787y1Wd5apuCcXDHFu0HL1wPGbhz6lL2WL2VYrtE6NPZW7usXAEy1WZ5epGInCMMLhTBsCQ5erTyhXVlAASQROIjO0FvHBFh+evzparEMvVsp8XMGZ5HuHL3cZGzpu884kxZtN/1HLVynL1uiRJkvQFUg1OaKSaqSkAAAAASUVORK5CYII='
def write_json_atomic(path, payload, indent=None):
    dir_name = os.path.dirname(os.path.abspath(path))
    if dir_name:
        os.makedirs(dir_name, exist_ok=True)
    fd, tmp_path = tempfile.mkstemp(prefix=".dinoscreener_", suffix=".tmp", dir=dir_name or None)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(payload, f, indent=indent)
        os.replace(tmp_path, path)
    except Exception:
        try:
            os.unlink(tmp_path)
        except OSError:
            pass
        raise


class WindowsPowerStatus(ctypes.Structure):
    _fields_ = [
        ("ACLineStatus", ctypes.c_ubyte),
        ("BatteryFlag", ctypes.c_ubyte),
        ("BatteryLifePercent", ctypes.c_ubyte),
        ("SystemStatusFlag", ctypes.c_ubyte),
        ("BatteryLifeTime", ctypes.c_uint32),
        ("BatteryFullLifeTime", ctypes.c_uint32),
    ]


def read_battery_status():
    if sys.platform == "win32":
        status = WindowsPowerStatus()
        if not ctypes.windll.kernel32.GetSystemPowerStatus(ctypes.byref(status)):
            return None
        percent = status.BatteryLifePercent
        if status.BatteryFlag == 128 or percent > 100:
            return None
        charging = status.BatteryFlag != 255 and bool(status.BatteryFlag & 8)
        return percent, charging, status.SystemStatusFlag == 1

    if sys.platform.startswith("linux"):
        for battery in sorted(Path("/sys/class/power_supply").glob("BAT*")):
            try:
                percent = int((battery / "capacity").read_text().strip())
            except (OSError, ValueError):
                continue
            if 0 <= percent <= 100:
                try:
                    charging = (battery / "status").read_text().strip().lower() == "charging"
                except OSError:
                    charging = False
                return percent, charging, False
    return None


UPDATE_CHECK_INTERVAL_S = 7 * 86400


def is_on_ac_power():
    """Return True when plugged into AC power or running on a desktop without a battery."""
    if sys.platform == "win32":
        status = WindowsPowerStatus()
        if not ctypes.windll.kernel32.GetSystemPowerStatus(ctypes.byref(status)):
            return False
        return status.ACLineStatus != 0
    if sys.platform.startswith("linux"):
        supply_root = Path("/sys/class/power_supply")
        if not supply_root.exists():
            return True
        bats = sorted(supply_root.glob("BAT*"))
        if not bats:
            return True
        for node in sorted(supply_root.iterdir()):
            try:
                supply_type = (node / "type").read_text().strip().lower()
            except OSError:
                continue
            if supply_type == "mains":
                try:
                    if (node / "online").read_text().strip() == "1":
                        return True
                except OSError:
                    pass
        for bat in bats:
            try:
                state = (bat / "status").read_text().strip().lower()
            except OSError:
                continue
            if state == "discharging":
                return False
            if state in ("charging", "full", "not charging"):
                return True
        return True
    return True


def should_run_idle_update_check(config, now=None):
    """Gate screensaver update checks to once every 7 days while on AC/desktop power."""
    current = time.time() if now is None else float(now)
    try:
        last_check = float((config or {}).get("last_update_check") or 0.0)
    except (TypeError, ValueError):
        last_check = 0.0
    if (current - last_check) < UPDATE_CHECK_INTERVAL_S:
        return False
    return is_on_ac_power()


def format_release_notes(body, max_lines=4):
    """Strip GitHub markdown noise into a compact HTML snippet for About update cards."""
    if not body:
        return ""
    lines = []
    for raw in body.splitlines():
        line = raw.strip()
        if not line or line.startswith(("<!--", "---", "***", "___")):
            continue
        if re.match(r"^(?:[-*+•]\s*)?\*\*Full Changelog\*\*:?\s+https?://", line, re.IGNORECASE):
            continue
        line = re.sub(r"^#{1,6}\s+", "", line)
        line = re.sub(r"!\[[^\]]*\]\([^)]+\)", "", line)
        line = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", line)
        line = re.sub(r"<[^>]+>", "", line)
        line = re.sub(r"[*_`]{1,3}", "", line)
        line = re.sub(r"^[-*+•]\s+", "• ", line).strip()
        if not line or line == "•":
            continue
        if len(line) > 96:
            line = line[:93].rstrip() + "…"
        lines.append(line)
        if len(lines) >= max_lines:
            break
    if not lines:
        return ""
    items_html = "<br>".join(html.escape(item) for item in lines)
    return (
        '<div style="color:#8FA0B3; font-size:9.5px; font-weight:700; '
        'letter-spacing:0.6px; margin-bottom:4px;">WHAT\'S NEW</div>'
        f'<div style="color:#C8D3DF; font-size:11px; line-height:1.45;">{items_html}</div>'
    )


def sanitize_desktop_config(defaults, loaded):
    """Merge loaded JSON onto defaults while enforcing expected types and bounds."""
    out = dict(defaults)
    if not isinstance(loaded, dict):
        return out
    for key, val in loaded.items():
        if key not in out:
            out[key] = val
            continue
        default_val = out[key]
        if key == "clock_scales":
            if isinstance(val, dict):
                cleaned = dict(default_val)
                for mk, mv in val.items():
                    if isinstance(mv, (int, float)) and not isinstance(mv, bool):
                        cleaned[str(mk)] = max(0.15, min(0.95, float(mv)))
                out[key] = cleaned
        elif key == "leading_zeros":
            if isinstance(val, dict):
                cleaned = dict(default_val)
                for mk, mv in val.items():
                    if isinstance(mv, bool):
                        cleaned[str(mk)] = mv
                out[key] = cleaned
            elif isinstance(val, bool):
                out[key] = {k: val for k in default_val}
        elif isinstance(default_val, bool):
            if isinstance(val, bool):
                out[key] = val
        elif isinstance(default_val, int):
            if isinstance(val, (int, float)) and not isinstance(val, bool):
                iv = int(val)
                if key == "brightness":
                    iv = max(10, min(100, iv))
                elif key == "chime_volume":
                    iv = max(5, min(100, iv))
                elif key in ("clock_style", "last_clock_style"):
                    iv = iv if 0 <= iv < len(MODE_NAMES) else default_val
                out[key] = iv
        elif isinstance(default_val, float):
            if isinstance(val, (int, float)) and not isinstance(val, bool) and math.isfinite(val):
                out[key] = float(val)
        elif isinstance(default_val, str):
            if isinstance(val, str):
                out[key] = val
    return out


def get_app_config_dir():
    if sys.platform.startswith("linux"):
        return os.path.join(os.environ.get('XDG_CONFIG_HOME', os.path.expanduser('~/.config')), 'dinoscreener')
    return os.path.join(os.environ.get('APPDATA', os.path.expanduser('~')), 'Dinoscreener')


def show_update_toast(latest_tag):
    """Fire a detached clickable OS notification after exiting /s cleanly."""
    if not latest_tag:
        return
    title = "Dinoscreener update available"
    message = f"{latest_tag} is ready — click to open Settings & install."
    if getattr(sys, "frozen", False):
        launch_exe = sys.executable
        launch_arg = "/c"
    else:
        launch_exe = sys.executable
        launch_arg = f'"{os.path.abspath(__file__)}" /c'

    if sys.platform == "win32":
        ps_title = title.replace("'", "''")
        ps_msg = message.replace("'", "''")
        ps_exe = launch_exe.replace("'", "''")
        ps_arg = launch_arg.replace("'", "''")
        ps_script = (
            f"$t = '{ps_title}'; $m = '{ps_msg}'; $exe = '{ps_exe}'; $arg = '{ps_arg}';\n"
            "try {\n"
            "  Add-Type -AssemblyName System.Windows.Forms, System.Drawing;\n"
            "  $n = New-Object System.Windows.Forms.NotifyIcon;\n"
            "  try { $n.Icon = [System.Drawing.Icon]::ExtractAssociatedIcon($exe) } catch {}\n"
            "  if ($null -eq $n.Icon) { $n.Icon = [System.Drawing.SystemIcons]::Information }\n"
            "  $n.Text = 'Dinoscreener';\n"
            "  $n.Visible = $true;\n"
            "  $n.add_BalloonTipClicked({\n"
            "    try { Start-Process -FilePath $exe -ArgumentList $arg } catch {}\n"
            "    [System.Windows.Forms.Application]::ExitThread();\n"
            "  });\n"
            "  $n.add_BalloonTipClosed({ [System.Windows.Forms.Application]::ExitThread() });\n"
            "  $timer = New-Object System.Windows.Forms.Timer;\n"
            "  $timer.Interval = 8000;\n"
            "  $timer.add_Tick({ $timer.Stop(); [System.Windows.Forms.Application]::ExitThread() });\n"
            "  $timer.Start();\n"
            "  $n.ShowBalloonTip(7000, $t, $m, [System.Windows.Forms.ToolTipIcon]::Info);\n"
            "  [System.Windows.Forms.Application]::Run();\n"
            "  $n.Visible = $false;\n"
            "  $n.Dispose();\n"
            "} catch {}\n"
        )
        encoded = base64.b64encode(ps_script.encode("utf-16le")).decode("ascii")
        flags = getattr(subprocess, "CREATE_NO_WINDOW", 0) | getattr(subprocess, "DETACHED_PROCESS", 0)
        try:
            subprocess.Popen(
                ["powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand", encoded],
                stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                creationflags=flags,
            )
        except OSError:
            pass
    elif sys.platform.startswith("linux"):
        notify = shutil.which("notify-send")
        if notify:
            launch_cmd = [sys.executable, "/c"] if getattr(sys, "frozen", False) else [sys.executable, os.path.abspath(__file__), "/c"]
            try:
                subprocess.Popen(
                    [sys.executable, "-c",
                     "import subprocess, sys; "
                     "r = subprocess.run([sys.argv[1], '-a', sys.argv[2], '--action=open=Open Settings', sys.argv[3], sys.argv[4]], capture_output=True, text=True); "
                     "(subprocess.run([sys.argv[1], '-a', sys.argv[2], sys.argv[3], sys.argv[4]]) if r.returncode != 0 else None); "
                     "(subprocess.Popen(sys.argv[5:]) if 'open' in (r.stdout or '').split() else None)",
                     notify, APP_NAME, title, message, *launch_cmd],
                    stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                    start_new_session=True,
                )
            except OSError:
                pass


def perform_idle_update_check(config_path, config, state, fetch_fn=None):
    """Run one quiet release check during /s without mutating the live canvas."""
    try:
        meta = {}
        with state["lock"]:
            etag = config.get("update_etag", "")
        fetcher = fetch_fn or UpdateCheckerWorker.fetch_release
        has_update, latest_tag, _body, _url = fetcher(etag=etag, meta=meta)
        with state["lock"]:
            config["last_update_check"] = time.time()
            if meta.get("etag"):
                config["update_etag"] = meta["etag"]
            write_json_atomic(config_path, config, indent=4)
            if has_update and latest_tag and latest_tag != config.get("last_notified_tag", ""):
                state["pending_toast"] = latest_tag
    except Exception:
        pass


def flush_idle_update_toast(config_path, config, state, toast_fn=None):
    """Emit at most one OS update notification per release once /s exits."""
    pending_tag = ""
    with state["lock"]:
        candidate = state.get("pending_toast", "")
        if candidate and candidate != config.get("last_notified_tag", ""):
            pending_tag = candidate
            config["last_notified_tag"] = pending_tag
            try:
                write_json_atomic(config_path, config, indent=4)
            except OSError:
                pass
    if pending_tag:
        (toast_fn or show_update_toast)(pending_tag)


MODE_NAMES = ("Flip Clock", "Rotary Clock", "Dino Runner", "Ambient Mode")
AMBIENT_ONLY = 3
ORB_PALETTES = {
    "Deep Blue": ("#0c77ff", "#0038ff", "#4138d2"),
    "Aurora Mint": ("#42d8bc", "#158e8b", "#3773ba"),
    "Warm Ember": ("#ff9d64", "#db4832", "#a74371"),
}
ORB_SPEEDS = {"Slow": 0.5, "Gentle": 1.0, "Lively": 1.5}
RAINBOW_PERIODS = {"Slow": 144.0, "Gentle": 96.0, "Lively": 64.0}
RAINBOW_SPEED_LABELS = {"Slow": "Gradual", "Gentle": "Smooth", "Lively": "Vivid"}
RAINBOW_PALETTES = tuple(tuple(QColor(color) for color in palette) for palette in (
    ("#8ea9de", "#6f77be", "#a891ce"),  # Periwinkle
    ("#b19bd5", "#876db4", "#cc9cc4"),  # Lavender
    ("#d5a2b5", "#ad789a", "#d6a992"),  # Rose
    ("#dcb792", "#b58f6f", "#d0c79c"),  # Apricot
    ("#9ebc9a", "#6e9e8b", "#a8c5aa"),  # Sage
    ("#8cbebc", "#6599ad", "#91abd2"),  # Sea glass
))


def blend_orb_palettes(source, target, amount):
    return tuple(QColor.fromRgbF(
        *(old_value + (new_value - old_value) * amount
          for old_value, new_value in zip(old.getRgbF()[:3], new.getRgbF()[:3])))
        for old, new in zip(source, target))


class RainbowCycle:
    def __init__(self):
        self.phase = 0.0
        self.started = time.monotonic()
        self.period = RAINBOW_PERIODS["Gentle"]

    def phase_at(self, now):
        return (self.phase + (now - self.started) / self.period) % 1.0

    def set_period(self, period):
        if period != self.period:
            now = time.monotonic()
            self.phase = self.phase_at(now)
            self.started = now
            self.period = period

    def colors_at(self, now):
        position = self.phase_at(now) * len(RAINBOW_PALETTES)
        index = int(position)
        weight = position - index
        eased = weight * weight * (3.0 - 2.0 * weight)
        return blend_orb_palettes(RAINBOW_PALETTES[index],
                                  RAINBOW_PALETTES[(index + 1) % len(RAINBOW_PALETTES)], eased)


def orb_palette(preset, seed, accent):
    if preset == "Rainbow":
        return RAINBOW_PALETTES[0]
    if preset not in (*ORB_PALETTES, "Match Theme", "Custom"):
        preset = "Deep Blue"
    if preset in ORB_PALETTES:
        return tuple(QColor(color) for color in ORB_PALETTES[preset])
    color = QColor(accent if preset == "Match Theme" else seed)
    if not color.isValid():
        return orb_palette("Deep Blue", "", "")
    hue, sat, value, _ = color.getHsvF()
    return tuple(QColor.fromHsvF((max(0, hue) + shift) % 1, sat, value * strength)
                 for shift, strength in ((0, 1), (0.045, 0.82), (-0.045, 0.92)))


def orb_palette_icon(colors, density):
    swatches = QPixmap(round(32 * density), round(12 * density))
    swatches.setDevicePixelRatio(density)
    swatches.fill(Qt.GlobalColor.transparent)
    painter = QPainter(swatches)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing)
    painter.setPen(Qt.PenStyle.NoPen)
    for index, color in enumerate(colors):
        painter.setBrush(color)
        painter.drawRoundedRect(QRectF(11 * index, 2, 10, 8), 3, 3)
    painter.end()
    return QIcon(swatches)


class CrispAestheticFlipClock(QWidget):
    ambient_toggled = pyqtSignal()

    def __init__(self, accent_color="#8F96BF", enable_win_key=False, strict_exit=False, show_info=True, preview_mode=False, brightness=100, clock_style=1, clock_scales=None, use_24hr=False, leading_zeros=None, config_path=None, full_config=None, ignore_media_keys=False, dino_font="Bungee", live_weather=False, pixel_shift=False, primary_font="", character_type="dino", custom_character_image="", show_weather=True, show_battery=True, use_fahrenheit=False, ambient_mode=False, hourly_chime=False, chime_preset="acoustic_bell", chime_volume=45, custom_chime_path="", parent=None, studio_mode=False, flip_ambient_lock=True, flip_ambient_mode=True, target_screen=None):
        super().__init__(parent)
        self.studio_mode = studio_mode
        self._target_screen = target_screen
        if not preview_mode:
            self.setAttribute(Qt.WidgetAttribute.WA_OpaquePaintEvent, True)
        self.last_pos = None
        self.enable_frame_caching = False
        self.cached_frame = None
        self.clock_scales = clock_scales if clock_scales else {"0": 0.45, "1": 0.45, "2": 0.45}
        self.config_path = config_path
        self.full_config = full_config if full_config else {}
        
        self.target_time = QTime.currentTime()
        self.old_time = self.target_time
        self.dino_roll_started = None
        
        self.animating = False
        self.anim_progress = 0.0
        self.time_elapsed = 0.0
        self.pixel_shift_epoch = time.monotonic()
        self.scale_callback = None
        self.hourly_chime = hourly_chime
        self.chime_preset = chime_preset
        self.chime_volume = chime_volume
        self.custom_chime_path = custom_chime_path
        self.last_chime_hour = -1
        self.dino_frame_step = 0.0
        
        # States
        self.flip_ambient_mode = flip_ambient_mode
        self.ambient_preference = ambient_mode
        self.flip_ambient_lock = flip_ambient_lock
        self.clock_style = clock_style if clock_style in range(len(MODE_NAMES)) else 2
        self.last_clock_style = self.full_config.get("last_clock_style", 2)
        if self.last_clock_style not in range(AMBIENT_ONLY):
            self.last_clock_style = 2
        if self.clock_style != AMBIENT_ONLY:
            self.last_clock_style = self.clock_style
        self.orb_rate = 1.0
        self.orb_speed = 1.0
        self.orb_colors = orb_palette("Deep Blue", "", "")
        self.orb_source = self.orb_colors
        self.orb_target = self.orb_colors
        self.orb_blend_started = time.monotonic()
        self.rainbow_cycle = RainbowCycle()
        self.rainbow_active = False
        self.set_orbs(self.full_config, accent_color, animate=False)
        self.bg_opacity = float(self.show_bg)
        
        # Dino Game State
        self.dino_active = False
        self.dino_y = 0.0 
        self.dino_vy = 0.0
        self.dino_frame = 0
        self.dino_obstacles = []
        self.dino_clouds = []
        self.ground_x = 0.0
        self.dino_speed = 8.0 
        self.dino_dead = False
        self.dino_timer_msec = 0
        self.dino_sound = False
        
        # --- CUSTOMIZATION ---
        self.rotary_accent = QColor(accent_color) 
        self.enable_win_key = enable_win_key
        self.strict_exit = strict_exit
        self.show_info = show_info
        self.show_weather = show_weather
        self.show_battery = show_battery
        self.use_fahrenheit = use_fahrenheit
        self.preview_mode = preview_mode
        self.brightness = brightness
        self.use_24hr = use_24hr
        if leading_zeros is None:
            self.leading_zeros = {"0": False, "1": True, "2": False}
        elif isinstance(leading_zeros, bool):
            self.leading_zeros = {"0": leading_zeros, "1": True, "2": leading_zeros}
        else:
            self.leading_zeros = {"0": False, "1": True, "2": False, **leading_zeros}
        self.ignore_media_keys = ignore_media_keys or (strict_exit and not studio_mode)
        self.dino_font = dino_font
        self.live_weather = live_weather
        self.pixel_shift = pixel_shift
        self.primary_font = primary_font
        self.primary_font_family = ""
        
        self.character_type = character_type
        self.custom_character_image = custom_character_image
        self.custom_char_pixmap = QPixmap()
        if self.custom_character_image:
            import os
            if os.path.exists(self.custom_character_image):
                self.custom_char_pixmap.load(self.custom_character_image)
        
        if self.primary_font:
            import os
            if os.path.exists(self.primary_font):
                font_id = QFontDatabase.addApplicationFont(self.primary_font)
                if font_id != -1:
                    families = QFontDatabase.applicationFontFamilies(font_id)
                    if families:
                        self.primary_font_family = families[0]
                        
        app = QApplication.instance()
        if not hasattr(app, "_rotary_weather"):
            app._rotary_weather = WeatherWorker(app)
            app.aboutToQuit.connect(app._rotary_weather.wait_for_completion)
        self.weather_service = app._rotary_weather


        
        self.sprite_pixmap = QPixmap()
        try:
            ba = QByteArray.fromBase64(SPRITE_B64.encode('utf-8'))
            image = QImage.fromData(ba)
            if image.format() == QImage.Format.Format_Indexed8:
                for idx, rgba in enumerate(image.colorTable()):
                    c = QColor.fromRgba(rgba)
                    if c.alpha() > 0 and c.red() >= 240 and c.green() >= 240 and c.blue() >= 240:
                        image.setColor(idx, 0)
            image = image.convertToFormat(QImage.Format.Format_ARGB32)
            image.invertPixels(QImage.InvertMode.InvertRgb)
            self.sprite_pixmap = QPixmap.fromImage(image)
        except Exception as e:
            print("Sprite load failed", e)
            
        self.initUI()
        self._gpu_surface=ClockGLSurface(self) if clock_gpu_available() else None

    def update(self,*args):
        surface=getattr(self,'_gpu_surface',None)
        if surface is not None:
            surface.update(*args)
            if surface.isValid():return
        super().update(*args)

    def resizeEvent(self,event):
        super().resizeEvent(event)
        surface=getattr(self,'_gpu_surface',None)
        if surface is not None:surface.setGeometry(self.rect())

    def set_accent_color(self, hex_col):
        self.rotary_accent = QColor(hex_col)
        self.update()
        
    def set_show_info(self, show):
        self.show_info = show
        self.update()
        
    def set_brightness(self, val):
        self.brightness = val
        self.update()
        
    def set_custom_character(self, path):
        self.custom_character_image = path
        if path:
            import os
            if os.path.exists(path):
                self.custom_char_pixmap.load(path)
            else:
                self.custom_char_pixmap = QPixmap()
        else:
            self.custom_char_pixmap = QPixmap()
        self.update()
        
    def initUI(self):
        if not self.preview_mode and not getattr(self, 'studio_mode', False):
            self.setWindowFlags(Qt.WindowType.FramelessWindowHint | Qt.WindowType.WindowStaysOnTopHint)
            if getattr(self, '_target_screen', None) is not None:
                self.setScreen(self._target_screen)
                self.setGeometry(self._target_screen.geometry())
            self.showFullScreen()
            self.setCursor(Qt.CursorShape.BlankCursor)
            self.setMouseTracking(True)
        elif getattr(self, 'studio_mode', False):
            self.setMouseTracking(True)
        
        self.sync_timer = QTimer(self)
        self.sync_timer.timeout.connect(self.checkTime)
        self.sync_timer.start(200)

        # High-Refresh Rate & Delta Frame Pacing (Smooth on 165Hz, 144Hz, 120Hz, 60Hz)
        screen = self.screen() or QApplication.primaryScreen()
        hz = screen.refreshRate() if screen else 60.0
        if not hz or hz <= 30.0:
            hz = 60.0
        self.display_hz = hz
        self.target_frame_interval = max(5, int(round(1000.0 / hz)))
        self.last_frame_time = time.perf_counter()

        self.anim_timer = QTimer(self)
        self.anim_timer.setTimerType(Qt.TimerType.PreciseTimer)
        self.anim_timer.timeout.connect(self.updateAnimation)
        self.anim_timer.start(self.target_frame_interval)


    @property
    def ambient_locked(self):
        return self.clock_style == 0 and self.flip_ambient_lock

    @property
    def show_bg(self):
        return self.clock_style == AMBIENT_ONLY or (
            self.flip_ambient_mode if self.ambient_locked else self.ambient_preference
        )

    def select_style(self, style):
        if style != self.clock_style and self.isVisible():
            self._mode_fade_started = time.monotonic()
            self._mode_slide_dir = 1 if style > self.clock_style else -1
        if style != AMBIENT_ONLY:
            self.last_clock_style = style
        self.clock_style = style

    def set_orbs(self, config, accent, animate=True):
        self.orb_speed = ORB_SPEEDS.get(config.get("orb_speed"), 1.0)
        palette = config.get("orb_palette", "Deep Blue")
        was_rainbow = self.rainbow_active
        self.rainbow_active = palette == "Rainbow"
        self.rainbow_cycle.set_period(RAINBOW_PERIODS.get(config.get("orb_change_speed"), 96.0))
        now = time.monotonic()
        target = (self.rainbow_cycle.colors_at(now) if self.rainbow_active else
                  orb_palette(palette, config.get("orb_custom", "#7467dd"), accent))
        if not animate:
            self.orb_colors = self.orb_source = self.orb_target = target
            self.orb_blend_started = now - 0.32
        elif was_rainbow != self.rainbow_active or (not self.rainbow_active and self.orb_target != target):
            self.orb_source = self.orb_colors
            self.orb_target = target
            self.orb_blend_started = now

    def update_orb_colors(self):
        if not self.rainbow_active and self.orb_colors == self.orb_target:
            return
        now = time.monotonic()
        target = self.rainbow_cycle.colors_at(now) if self.rainbow_active else self.orb_target
        amount = min(1.0, (now - self.orb_blend_started) / 0.32)
        self.orb_colors = target if amount == 1.0 else blend_orb_palettes(self.orb_source, target, amount)


    def toggle_ambient(self):
        if self.clock_style == AMBIENT_ONLY:
            self.select_style(self.last_clock_style)
        elif self.ambient_locked:
            self.flip_ambient_mode = not self.flip_ambient_mode
        else:
            self.ambient_preference = not self.ambient_preference
        self.anim_timer.setInterval(self.target_frame_interval)
        self.update()
        self.ambient_toggled.emit()

    def save_live_config(self):
        if not self.preview_mode and self.config_path and self.full_config is not None:
            self.full_config["clock_scales"] = self.clock_scales
            self.full_config["clock_style"] = self.clock_style
            self.full_config["last_clock_style"] = self.last_clock_style
            self.full_config["ambient_mode"] = self.ambient_preference
            self.full_config["flip_ambient_mode"] = self.flip_ambient_mode
            try:
                write_json_atomic(self.config_path, self.full_config)
            except Exception:
                pass

    def closeEvent(self, event):
        if (
            self.strict_exit
            and not self.preview_mode
            and not getattr(self, "studio_mode", False)
            and not getattr(self, "_allow_locked_close", False)
        ):
            event.ignore()
            return
        if hasattr(self, "anim_timer"):
            self.anim_timer.stop()
        if hasattr(self, "sync_timer"):
            self.sync_timer.stop()
        if not self.preview_mode and not getattr(self, "studio_mode", False):
            app = QApplication.instance()
            if app is not None:
                for w in list(app.topLevelWidgets()):
                    if w is not self and isinstance(w, CrispAestheticFlipClock) and not w.preview_mode and not getattr(w, "studio_mode", False):
                        w._allow_locked_close = True
                        w.close()
                app.quit()
        super().closeEvent(event)

    def checkTime(self):
        if self.clock_style == 1 and self.show_weather and self.isVisible():
            self.weather_service.refresh_if_due()
        now = QTime.currentTime()
        if (now.hour(), now.minute()) != (self.target_time.hour(), self.target_time.minute()):
            next_minute = self.target_time.addSecs(60)
            consecutive = (next_minute.hour(), next_minute.minute()) == (now.hour(), now.minute())
            self.dino_roll_started = time.monotonic() if self.clock_style == 2 and consecutive else None
            self.dino_roll_from = self.target_time
            self.old_time = self.target_time
            self.target_time = QTime(now.hour(), now.minute())
            self.animating = True
            self.anim_progress = 0.0
            # Restore native high-refresh rate for flip card animation
            if hasattr(self, 'anim_timer') and hasattr(self, 'target_frame_interval'):
                self.anim_timer.setInterval(self.target_frame_interval)

        # Chime once at the start of each hour in the running screensaver.
        if self.hourly_chime and not self.preview_mode:
            if now.minute() == 0 and now.hour() != self.last_chime_hour:
                self.last_chime_hour = now.hour()
                play_chime(
                    preset=getattr(self, 'chime_preset', 'acoustic_bell'),
                    volume=getattr(self, 'chime_volume', 45),
                    custom_path=getattr(self, 'custom_chime_path', '')
                )

    def updateAnimation(self):
        now_time = time.perf_counter()
        if not hasattr(self, 'last_frame_time'):
            self.last_frame_time = now_time
        dt = max(0.001, min(0.05, now_time - self.last_frame_time))
        self.last_frame_time = now_time
        time_factor = dt / 0.0166667

        if self.show_bg and self.bg_opacity < 1.0:
            self.bg_opacity = min(1.0, self.bg_opacity + (0.04 * time_factor))
        elif not self.show_bg and self.bg_opacity > 0.0:
            self.bg_opacity = max(0.0, self.bg_opacity - (0.04 * time_factor))
            
        target_rate = self.orb_speed if self.clock_style == AMBIENT_ONLY else 1.0
        self.orb_rate += (target_rate - self.orb_rate) * min(1.0, dt * 8)
        self.time_elapsed += dt * self.orb_rate
        
        # Dino Game Loop with Delta-Time Physics (Buttery smooth on 165Hz)
        if self.clock_style == 2:
            self.dino_timer_msec += int(dt * 1000)
            
            if not self.dino_dead:
                # Physics scaled by time factor
                self.dino_y += self.dino_vy * time_factor
                if self.dino_y > 0:
                    self.dino_vy -= 0.6 * time_factor # gravity
                else:
                    self.dino_y = 0
                    self.dino_vy = 0
                
                # Ground scroll scaled by time factor
                self.ground_x -= self.dino_speed * time_factor
                if self.ground_x <= -1200:
                    self.ground_x += 1200

                # Clouds
                if len(self.dino_clouds) < 3:
                    if random.random() < (0.01 * time_factor):
                        self.dino_clouds.append({'x': self.width() + 100, 'y': random.randint(int(self.height()*0.5), int(self.height()*0.75)), 'speed': self.dino_speed * 0.2})
                for c in self.dino_clouds:
                    c['x'] -= c['speed'] * time_factor
                self.dino_clouds = [c for c in self.dino_clouds if c['x'] > -100]

                if len(self.dino_obstacles) == 0:
                    self.dino_obstacles.append({'x': self.width() + 200, 'w': 25, 'h': 50, 'type': 'large1'})
                else:
                    last_obs = self.dino_obstacles[-1]
                    if self.width() - last_obs['x'] > 400 + random.randint(0, 400):
                        obs_type = random.randint(0, 8)
                        if obs_type == 0:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 17, 'h': 35, 'type': 'small1'})
                        elif obs_type == 1:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 34, 'h': 35, 'type': 'small2'})
                        elif obs_type == 2:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 51, 'h': 35, 'type': 'small3'})
                        elif obs_type == 3:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 25, 'h': 50, 'type': 'large1'})
                        elif obs_type == 4:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 50, 'h': 50, 'type': 'large2'})
                        elif obs_type == 5:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 75, 'h': 50, 'type': 'large3'})
                        elif obs_type == 6:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 46, 'h': 40, 'type': 'crow', 'y_off': 20})
                        elif obs_type == 7:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 46, 'h': 40, 'type': 'crow', 'y_off': 50})
                        elif obs_type == 8:
                            self.dino_obstacles.append({'x': self.width() + 50, 'w': 46, 'h': 40, 'type': 'crow', 'y_off': 80})
                
                for obs in self.dino_obstacles:
                    obs['x'] -= self.dino_speed * time_factor
                
                self.dino_obstacles = [o for o in self.dino_obstacles if o['x'] > -100]
                
                # Auto-play AI
                dino_x = self.width() * 0.2
                dino_w = 40
                
                next_obs = None
                for obs in self.dino_obstacles:
                    if obs['x'] + obs['w'] > dino_x:
                        next_obs = obs
                        break
                        
                if next_obs:
                    dist = next_obs['x'] - (dino_x + dino_w)
                    if dist < 120 and self.dino_y == 0:
                        if next_obs.get('type') == 'crow' and next_obs.get('y_off', 0) >= 47:
                            pass # run under it
                        else:
                            self.dino_vy = 12.0
                                
            self.dino_frame_step += time_factor
            if self.dino_frame_step >= 1.0:
                steps = int(self.dino_frame_step)
                self.dino_frame = (self.dino_frame + steps) % 20
                self.dino_frame_step -= steps
        
        if self.animating:
            self.anim_progress += 0.035 * time_factor
            if self.anim_progress >= 1.0:
                self.anim_progress = 1.0
                self.animating = False
                self.old_time = self.target_time

        # Dynamic Frame Throttle (Power Optimization):
        # When Flip Clock is static (not animating, no ambient glow, and not preview mode),
        # throttle frame timer from 165Hz/60Hz down to 1000ms (1 FPS), dropping CPU usage to < 0.5%
        if self.clock_style == 0 and not self.animating and not self.show_bg and self.bg_opacity <= 0.0 and (time.monotonic() - getattr(self, "_mode_fade_started", -10.0) >= 0.20):
            if self.anim_timer.interval() != 1000:
                self.anim_timer.setInterval(1000)
        else:
            # Fractional refresh periods (175Hz = 5.714ms) must not be rounded
            # permanently to 6ms/166Hz. Alternate integer timer waits against a
            # monotonic deadline, and skip missed deadlines instead of bursting.
            period=1/max(30,self.display_hz)
            deadline=getattr(self,'_next_frame_due',now_time)
            if deadline<now_time-period:deadline=now_time
            deadline+=period
            self._next_frame_due=deadline
            interval=max(1,round((deadline-time.perf_counter())*1000))
            if self.anim_timer.interval()!=interval:self.anim_timer.setInterval(interval)
                
        self.update()

    def get_time_strings(self, time_obj):
        hour = time_obj.hour()
        minute = time_obj.minute()
        is_pm = hour >= 12
        lz = self.leading_zeros.get(str(self.clock_style), False)
        if self.use_24hr:
            hour_str = f"{hour:02d}" if lz else str(hour)
            return hour_str, f"{minute:02d}", ""
        else:
            hour_12 = hour % 12
            if hour_12 == 0: hour_12 = 12
            hour_str = f"{hour_12:02d}" if lz else str(hour_12)
            return hour_str, f"{minute:02d}", "PM" if is_pm else "AM"

    # ==========================================
    # DESIGN 1: FLIPCLOCK
    # ==========================================
    def draw_card_base(self, painter, x, y, w, h, text, ampm):
        rect = QRectF(x, y, w, h)
        radius = h * 0.06 

        painter.setBrush(QColor(16, 20, 26, 180)) 
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawRoundedRect(rect, radius, radius)

        border_pen = QPen(QColor(255, 255, 255, 20), 1.0) 
        painter.setPen(border_pen)
        painter.setBrush(Qt.BrushStyle.NoBrush)
        painter.drawRoundedRect(rect, radius, radius)

        painter.setPen(QColor(250, 250, 250, 255))
        font = QFont()
        families = []
        if getattr(self, "primary_font_family", ""):
            families.append(self.primary_font_family)
        defaults = ["Google Sans", "Product Sans", "Segoe UI", "Arial"]
        if sys.platform.startswith("linux"):
            defaults.insert(0, "Google Sans Flex")
        families.extend(defaults)
        font.setFamilies(families)
        font.setPixelSize(int(h * 0.65)) 
        font.setWeight(QFont.Weight.Black) 
        font.setStretch(90) 
        font.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
        font.setHintingPreference(QFont.HintingPreference.PreferVerticalHinting)
        painter.setFont(font)
        
        painter.drawText(rect, Qt.AlignmentFlag.AlignCenter, text)

        if ampm:
            font_ampm = QFont()
            font_ampm.setFamilies(defaults)
            font_ampm.setPixelSize(int(h * 0.09))
            font_ampm.setWeight(QFont.Weight.Bold)
            font_ampm.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
            font_ampm.setHintingPreference(QFont.HintingPreference.PreferVerticalHinting)
            painter.setFont(font_ampm)
            
            padding_x = w * 0.08
            padding_y = h * 0.06
            ampm_rect = QRectF(x + padding_x, y + h - (h*0.15) - padding_y, w, h*0.15)
            painter.drawText(ampm_rect, Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignBottom, ampm)

    def draw_half_card(self, painter, x, y, w, h, text, ampm, is_top):
        painter.save()
        if is_top:
            painter.setClipRect(QRectF(x, y, w, h / 2))
        else:
            painter.setClipRect(QRectF(x, y + h / 2, w, h / 2))
        self.draw_card_base(painter, x, y, w, h, text, ampm)
        painter.restore()

    def drawMechanicalSplit(self, painter, x, y, w, h):
        split_thickness = max(4.0, h * 0.015)
        painter.setBrush(QColor(0, 0, 0, 255)) 
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawRect(QRectF(x, y + (h / 2) - (split_thickness / 2), w, split_thickness))

    def drawStaticCard(self, painter, x, y, w, h, text, ampm):
        self.draw_half_card(painter, x, y, w, h, text, ampm, is_top=True)
        self.draw_half_card(painter, x, y, w, h, text, ampm, is_top=False)
        self.drawMechanicalSplit(painter, x, y, w, h)

    def drawFlippingCard(self, painter, x, y, w, h, old_text, new_text, ampm):
        center_y = y + h / 2
        self.draw_half_card(painter, x, y, w, h, new_text, ampm, is_top=True)
        self.draw_half_card(painter, x, y, w, h, old_text, ampm, is_top=False)

        painter.save()
        painter.translate(x + w / 2, center_y)

        if self.anim_progress < 0.5:
            p = self.anim_progress * 2.0
            scale_y = max(0.001, 1.0 - p) 
            painter.scale(1.0, scale_y)
            painter.translate(-(x + w / 2), -center_y)
            self.draw_half_card(painter, x, y, w, h, old_text, ampm, is_top=True)
            painter.setClipRect(QRectF(x, y, w, h / 2))
            painter.fillRect(QRectF(x, y, w, h / 2), QColor(0, 0, 0, int(180 * p)))
        else:
            p = (self.anim_progress - 0.5) * 2.0
            scale_y = max(0.001, p)
            painter.scale(1.0, scale_y)
            painter.translate(-(x + w / 2), -center_y)
            self.draw_half_card(painter, x, y, w, h, new_text, ampm, is_top=False)
            painter.setClipRect(QRectF(x, center_y, w, h / 2))
            painter.fillRect(QRectF(x, center_y, w, h / 2), QColor(0, 0, 0, int(180 * (1.0 - p))))

        painter.restore()
        self.drawMechanicalSplit(painter, x, y, w, h)

    def draw_flipclock_style(self, painter, w, h):
        max_card_h = int((w * 0.88) / 1.77)
        card_h = max(40, min(int(h * self.clock_scales[str(self.clock_style)]), max_card_h))
        card_w = int(card_h * 0.85) 
        spacing = int(card_w * 0.08) 
        
        center_x = w // 2
        center_y = h // 2
        half_spacing = spacing // 2
        
        hour_x = int(center_x - half_spacing - card_w)
        minute_x = int(center_x + half_spacing)
        card_y = int(center_y - (card_h // 2))

        old_h_str, old_m_str, old_ampm = self.get_time_strings(self.old_time)
        new_h_str, new_m_str, new_ampm = self.get_time_strings(self.target_time)

        if self.animating and old_h_str != new_h_str:
            self.drawFlippingCard(painter, hour_x, card_y, card_w, card_h, old_h_str, new_h_str, new_ampm)
        else:
            self.drawStaticCard(painter, hour_x, card_y, card_w, card_h, new_h_str, new_ampm)

        if self.animating:
            self.drawFlippingCard(painter, minute_x, card_y, card_w, card_h, old_m_str, new_m_str, "")
        else:
            self.drawStaticCard(painter, minute_x, card_y, card_w, card_h, new_m_str, "")

    # ==========================================
    # DESIGN 2: MODERN PIXEL ROTARY (DUAL RING)
    # ==========================================
    def rotary_battery_status(self):
        now = time.monotonic()
        if now >= getattr(self, "_battery_check_due", float("-inf")):
            self._battery_display = read_battery_status()
            self._battery_check_due = now + 1
        return self._battery_display

    def condition_pixmap(self, code, day):
        if code <= 2:
            choices = ("sunny", "mostly_sunny", "partly_cloudy") if day else ("clear", "mostly_clear", "partly_clear")
            name = choices[code] if code >= 0 else "cloudy"
        elif code in (45, 48):
            name = "dust"
        elif code in (56, 57, 66, 67):
            name = "sleet_hail"
        elif 51 <= code <= 55:
            name = "drizzle"
        elif 71 <= code <= 77 or code in (85, 86):
            name = "snow_showers"
        elif 61 <= code <= 65 or 80 <= code <= 82:
            name = "showers"
        elif code in (95, 96, 99):
            name = "strong_tstorms"
        else:
            name = "cloudy"
        if not hasattr(self, "_weather_icons"):
            self._weather_icons = {}
        if name not in self._weather_icons:
            self._weather_icons[name] = QPixmap(str(Path(__file__).parent / "ui-assets" / "google-weather" / (name + ".png")))
        return self._weather_icons[name]

    @staticmethod
    def draw_rotary_digits(painter, bounds, previous, current, progress):
        metrics = QFontMetricsF(painter.font())
        count = max(len(previous), len(current))
        pairs = list(zip(previous.rjust(count), current.rjust(count)))
        def advance(char):
            return 0 if char == " " else metrics.horizontalAdvance(char)
        widths = [(advance(a), advance(b)) for a, b in pairs]
        slots = [a + (b - a) * progress for a, b in widths]
        x = bounds.center().x() - sum(slots) / 2
        baseline = bounds.center().y() + (metrics.ascent() - metrics.descent()) / 2
        travel = min(bounds.height(), metrics.height())
        painter.save()
        painter.setClipRect(QRectF(bounds.left(), bounds.center().y() - travel / 2,
                                   bounds.width(), travel), Qt.ClipOperation.IntersectClip)
        for (old, new), (a, b), width in zip(pairs, widths, slots):
            center = x + width / 2
            if old != new and old != " ":
                painter.drawText(QPointF(center - a / 2, baseline + progress * travel), old)
            if new != " ":
                offset = (progress - 1) * travel if old != new else 0
                painter.drawText(QPointF(center - b / 2, baseline + offset), new)
            x += width
        painter.restore()

    def draw_rotary_style(self, painter, w, h):
        wall = QTime.currentTime().msecsSinceStartOfDay() / 1000.0
        tick = time.perf_counter()
        if not hasattr(self, "_rotary_epoch"):
            self._rotary_epoch = tick - wall
        phase = (tick - self._rotary_epoch) % 86400
        if phase >= 86400.0:
            phase = 0.0
        if abs((phase - wall + 43200) % 86400 - 43200) > 0.05:
            self._rotary_epoch = tick - wall
            phase = wall % 86400
            if phase >= 86400.0:
                phase = 0.0
        sec_val = phase % 60
        minute = int(phase // 60) % 60
        hour = int(phase // 3600) % 24
        current = QTime(hour, minute)
        hour_str, minute_str, _ = self.get_time_strings(current)
        previous_phase = getattr(self, "_rotary_last_phase", phase)
        self._rotary_last_phase = phase
        elapsed = (phase - previous_phase) % 86400
        if int(previous_phase // 60) != int(phase // 60) or elapsed > 1:
            self._rotary_rolling = elapsed <= 1
        old_hour, old_minute = hour_str, minute_str
        progress = 1.0
        if getattr(self, "_rotary_rolling", False) and sec_val < 0.68:
            fraction = sec_val / 0.68
            progress = fraction * fraction * (3 - 2 * fraction)
            old_hour, old_minute, _ = self.get_time_strings(current.addSecs(-60))
        else:
            self._rotary_rolling = False

        h_eff = max(1, min(h, int(w * 9 / 16)))
        cx = float(w) * (0.14 if h > w else 0.10)
        cy = float(h) * 0.5
        R_min = float(w) * 0.22 
        R_sec = float(w) * 0.32 
        
        accent_color = self.rotary_accent
        pure_white = QColor(255, 255, 255)
        off_white = QColor("#F5F4EE")
        muted_grey = QColor(145, 150, 155) 

        # Helper for crisp DirectWrite subpixel antialiased text (Original Google Sans / Product Sans aesthetic)
        def make_rotary_font(sz, weight=QFont.Weight.Normal):
            key=(int(sz),int(weight))
            if not hasattr(self,'_rotary_fonts'):self._rotary_fonts={}
            if key in self._rotary_fonts:return self._rotary_fonts[key]
            f = QFont()
            families = ["Google Sans", "Product Sans", "Segoe UI", "Arial"]
            f.setFamilies(families)
            f.setPixelSize(int(sz))
            f.setWeight(weight)
            f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
            f.setHintingPreference(QFont.HintingPreference.PreferVerticalHinting)
            self._rotary_fonts[key]=f
            return f

        def draw_wheel_number(font, number, x, y, color):
            if not hasattr(self, "_wheel_outlines"):
                self._wheel_outlines = {}
            key = (font.pixelSize(), number)
            path = self._wheel_outlines.get(key)
            if path is None:
                if len(self._wheel_outlines) >= 96:
                    self._wheel_outlines.clear()
                path = QPainterPath()
                path.setFillRule(Qt.FillRule.WindingFill)
                path.addText(QPointF(), font, f"{number:02d}")
                center = path.boundingRect().center()
                path.translate(-center.x(), -center.y())
                self._wheel_outlines[key] = path
            painter.save()
            painter.setRenderHint(QPainter.RenderHint.Antialiasing)
            painter.translate(x, y)
            painter.fillPath(path, color)
            painter.restore()

        # --- MINUTE WHEEL ---
        def draw_minute_wheel(radius, val_float, font_size):
            font = make_rotary_font(font_size, QFont.Weight.Medium)
            tick_offset = w * 0.045 
            
            for i in range(60):
                angle_deg = (val_float - i) * 6.0
                norm_angle = (angle_deg + 180) % 360 - 180
                dist = abs(norm_angle)
                
                opacity = max(0.0, 1.0 - dist / 75.0) 
                if opacity <= 0.01: continue
                
                if dist < 8.0:
                    text_opacity = 0.0
                elif dist < 18.0:
                    text_opacity = (dist - 8.0) / 10.0 
                else:
                    text_opacity = max(0.0, 1.0 - (dist - 18.0) / 67.0)
                
                # 1. Render number upright with zero painter rotation (DirectWrite Subpixel ClearType)
                if i % 5 == 0 and text_opacity > 0.01:
                    rad = math.radians(angle_deg)
                    tx = cx + radius * math.cos(rad)
                    ty = cy + radius * math.sin(rad)
                    
                    color = QColor(muted_grey)
                    color.setAlpha(int(255 * text_opacity))
                    draw_wheel_number(font, i, tx, ty, color)

                # 2. Rotated Tick Lines
                rad = math.radians(angle_deg)
                dx, dy = math.cos(rad), math.sin(rad)
                outer = radius + tick_offset
                tick_color = QColor(120, 125, 130)
                
                if i % 5 == 0:
                    tick_color.setAlpha(int(200 * opacity))
                    painter.setPen(QPen(tick_color, 2.5)) 
                    tick_len = w * 0.005 
                else:
                    tick_color.setAlpha(int(150 * opacity))
                    painter.setPen(QPen(tick_color, 1.5)) 
                    tick_len = w * 0.002
                    
                painter.drawLine(QPointF(cx + (outer-tick_len)*dx, cy + (outer-tick_len)*dy),
                                 QPointF(cx + (outer+tick_len)*dx, cy + (outer+tick_len)*dy))

        # --- SECOND WHEEL (Perfect Unified Single-Track) ---
        def draw_second_wheel(radius, val_float, font_size):
            font = make_rotary_font(font_size, QFont.Weight.Medium)
            tick_offset = w * 0.022 
            
            for i in range(60):
                angle_deg = (val_float - i) * 6.0
                norm_angle = (angle_deg + 180) % 360 - 180
                
                opacity = max(0.0, 1.0 - abs(norm_angle) / 75.0) 
                if opacity <= 0.01: continue
                
                # 1. Render number upright with zero painter rotation (DirectWrite Subpixel ClearType)
                if i % 5 == 0:
                    rad = math.radians(angle_deg)
                    tx = cx + radius * math.cos(rad)
                    ty = cy + radius * math.sin(rad)
                    
                    color = QColor(accent_color)
                    color.setAlpha(int(255 * opacity))
                    draw_wheel_number(font, i, tx, ty, color)

                # 2. Rotated Tick Lines
                rad = math.radians(angle_deg)
                dx, dy = math.cos(rad), math.sin(rad)
                outer = radius + tick_offset
                tick_color = QColor(120, 125, 130)
                
                if i % 5 == 0:
                    tick_color.setAlpha(int(200 * opacity))
                    painter.setPen(QPen(tick_color, 2.5)) 
                    tick_len = w * 0.005 
                else:
                    tick_color.setAlpha(int(150 * opacity))
                    painter.setPen(QPen(tick_color, 1.5)) 
                    tick_len = w * 0.002
                    
                painter.drawLine(QPointF(cx + (outer-tick_len)*dx, cy + (outer-tick_len)*dy),
                                 QPointF(cx + (outer+tick_len)*dx, cy + (outer+tick_len)*dy))

        # 1. Draw flush rings 
        draw_minute_wheel(R_min, minute - (1 - progress), h_eff * 0.050)
        draw_second_wheel(R_sec, sec_val, h_eff * 0.035) 

        # 2. The Pill Enclosure
        pill_h = h_eff * 0.14
        pill_left = cx + R_min - w * 0.055 
        pill_right = cx + R_sec + w * 0.045
        pill_rect = QRectF(pill_left, cy - pill_h/2, pill_right - pill_left, pill_h)

        painter.setPen(QPen(QColor(accent_color.red(), accent_color.green(), accent_color.blue(), 220), 2.5)) 
        painter.setBrush(Qt.BrushStyle.NoBrush)
        painter.drawRoundedRect(pill_rect, pill_h/2, pill_h/2)

        # 3. Fixed Exact Minute inside Pill overlay
        font_min_fixed = make_rotary_font(h_eff * 0.070, QFont.Weight.Bold)
        painter.setFont(font_min_fixed)
        painter.setPen(pure_white)
        min_rect = QRectF(cx + R_min - w*0.06, cy - h_eff*0.05, w*0.12, h_eff*0.1)
        self.draw_rotary_digits(painter, min_rect, old_minute, minute_str, progress)

        # 4. Hard-Anchored Left Hour
        font_hr = make_rotary_font(h_eff * 0.28, QFont.Weight.Normal)
        painter.setFont(font_hr)
        painter.setPen(off_white)
        
        hr_rect = QRectF(max(0.0, cx - w * 0.15), cy - h_eff * 0.25, w * 0.30, h_eff * 0.50)
        self.draw_rotary_digits(painter, hr_rect, old_hour, hour_str, progress)

        # 5. Right Side Date, Weather & Battery Display
        date_now = QDate.currentDate()
        date_str_1 = date_now.toString("dd MMM yyyy").upper()
        date_str_2 = date_now.toString("dddd").upper()
        
        box_w = w * 0.3
        date_x = pill_right + w * 0.10
        center_x = date_x + box_w / 2
        
        if self.show_info:
            offset_y = cy - h_eff * 0.02
        else:
            offset_y = cy + h_eff * 0.015
        
        # Draw Center Aligned Date Text
        font_date_1 = QFont(["Google Sans Flex", "Segoe UI", "Arial"])
        font_date_1.setPixelSize(max(1, round(h_eff * 0.022)))
        font_date_1.setWeight(QFont.Weight.Medium)
        font_date_1.setLetterSpacing(QFont.SpacingType.AbsoluteSpacing, 4.0)
        
        font_date_2 = QFont(["Google Sans Flex", "Segoe UI", "Arial"])
        font_date_2.setPixelSize(max(1, round(h_eff * 0.038)))
        font_date_2.setWeight(QFont.Weight.Bold)
        font_date_2.setHintingPreference(QFont.HintingPreference.PreferNoHinting)
        font_date_2.setLetterSpacing(QFont.SpacingType.AbsoluteSpacing, 3.0)

        dpr = painter.device().devicePixelRatioF()
        date_key = (date_str_1, font_date_1.key())
        if getattr(self, "_date_key", None) != date_key:
            outline = QPainterPath()
            outline.setFillRule(Qt.FillRule.WindingFill)
            outline.addText(QPointF(), font_date_1, date_str_1)
            self._date_outline = outline
            self._date_bounds = outline.boundingRect()
            self._date_key = date_key
        painter.save()
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        date_bottom = offset_y - h_eff * 0.02 - font_date_1.pixelSize() * 0.2
        painter.translate(round((center_x - self._date_bounds.center().x()) * dpr) / dpr,
                          round((date_bottom - self._date_bounds.bottom()) * dpr) / dpr)
        painter.fillPath(self._date_outline, accent_color)
        painter.restore()

        key = (date_str_2, font_date_2.key(), dpr)
        if getattr(self, "_weekday_key", None) != key:
            outline = QPainterPath()
            outline.setFillRule(Qt.FillRule.WindingFill)
            outline.addText(QPointF(0, 0), font_date_2, date_str_2)
            ink = outline.boundingRect()
            width = max(1, math.ceil(ink.width() * dpr) + 2)
            height = max(1, math.ceil(ink.height() * dpr) + 2)
            image = QImage(width * 2, height * 2, QImage.Format.Format_ARGB32_Premultiplied)
            image.fill(Qt.GlobalColor.transparent)
            raster = QPainter(image)
            raster.setRenderHint(QPainter.RenderHint.Antialiasing)
            raster.translate(2, 2)
            raster.scale(2 * dpr, 2 * dpr)
            raster.translate(-ink.left(), -ink.top())
            raster.fillPath(outline, pure_white)
            raster.end()
            self._weekday_image = image.scaled(width, height, Qt.AspectRatioMode.IgnoreAspectRatio,
                                               Qt.TransformationMode.SmoothTransformation)
            self._weekday_image.setDevicePixelRatio(dpr)
            self._weekday_key = key
        mark = self._weekday_image
        left = round(center_x * dpr - mark.width() / 2) / dpr
        top = round((offset_y - h * 0.01 + font_date_2.pixelSize() * 0.23) * dpr) / dpr
        painter.drawImage(QPointF(left, top), mark)

        weather = self.weather_service.reading
        show_w = self.show_weather and weather is not None and -900 <= time.time() - weather["stamp"] <= 3600
        battery = self.rotary_battery_status() if self.show_info and self.show_battery else None
        show_b = battery is not None
        use_f = getattr(self, 'use_fahrenheit', False)
        
        if self.show_info and (show_w or show_b):
            info_y = offset_y + h * 0.05
            info_h = h * 0.04
            
            font_info = QFont(font_date_2)
            font_info.setPixelSize(max(1, round(h * 0.016)))
            font_info.setLetterSpacing(QFont.SpacingType.AbsoluteSpacing, 0.5)
            painter.setFont(font_info)
            fm = painter.fontMetrics()
            
            # Weather text
            weather_text = ""
            if show_w:
                temp = weather["temp"]
                weather_text = f"{temp * 9/5 + 32:.1f}°F" if use_f else f"{temp:.1f}°C"

            w_text_width = fm.horizontalAdvance(weather_text)
            em = font_info.pixelSize()
            icon_gap = em * 0.28
            battery_text_gap = em * 0.42
            weather_size = em * 1.25
            numeral_ink = fm.tightBoundingRect("0123456789%")
            bat_icon_h = numeral_ink.height()
            bat_icon_w = max(em * 1.7, bat_icon_h * 2.1)
            tip_width = em * 0.14
            bat_val, is_charging, saver = battery if show_b else (0, False, False)
            bat_text = f"{bat_val}%" if show_b else ""
            bat_text_w = fm.horizontalAdvance(bat_text)
            weather_width = weather_size + icon_gap + w_text_width if show_w else 0
            battery_width = bat_icon_w + tip_width + battery_text_gap + bat_text_w if show_b else 0
            separator_width = em * 1.48 if show_w and show_b else 0
            start = center_x - (weather_width + separator_width + battery_width) / 2
            mid_y = info_y + info_h / 2
            baseline = mid_y - (numeral_ink.y() + numeral_ink.height() / 2)
            weather_text_x = start + weather_size + icon_gap
            bat_icon_x = start + weather_width + separator_width
            bat_icon_y = mid_y - bat_icon_h / 2
            bat_text_x = bat_icon_x + bat_icon_w + tip_width + battery_text_gap
            if separator_width:
                painter.setPen(Qt.PenStyle.NoPen)
                painter.setBrush(QColor(120, 125, 130))
                r = max(1, em * 0.12)
                painter.drawEllipse(QPointF(start + weather_width + separator_width/2, mid_y), r, r)
            if show_w:
                pixmap = self.condition_pixmap(weather["code"], weather["day"])
                painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform)
                painter.drawPixmap(QRectF(start, mid_y-weather_size/2, weather_size, weather_size),
                                   pixmap, QRectF(pixmap.rect()))
                painter.setFont(font_info)
                painter.setPen(QColor(230, 235, 240))
                painter.drawText(QPointF(weather_text_x, baseline), weather_text)
                
            # Render Battery
            if show_b:
                painter.setPen(Qt.PenStyle.NoPen)
                if bat_val < 20:
                    track, fill = "#70494C", "#F1A6A8"
                elif saver:
                    track, fill = "#675B39", "#ECD28D"
                else:
                    track, fill = "#42594F", "#A5DCC1"
                painter.setBrush(QColor(track))
                painter.drawRoundedRect(QRectF(bat_icon_x, bat_icon_y, bat_icon_w, bat_icon_h), 2, 2)
                
                painter.setPen(Qt.PenStyle.NoPen)
                painter.setBrush(QColor(255, 255, 255))
                painter.drawRoundedRect(QRectF(bat_icon_x + bat_icon_w + tip_width*0.2, bat_icon_y + bat_icon_h*0.3, tip_width*0.8, bat_icon_h*0.4), 1, 1)
                
                fill_margin = max(0.6, bat_icon_h * 0.13)
                fill_w = (bat_icon_w - fill_margin * 2) * (bat_val / 100.0)
                fill_h = bat_icon_h - fill_margin * 2
                painter.setBrush(QColor(fill))
                if fill_w > 0:
                    painter.drawRoundedRect(QRectF(bat_icon_x + fill_margin, bat_icon_y + fill_margin, fill_w, fill_h), 1, 1)
                
                if is_charging:
                    painter.save()
                    painter.translate(bat_icon_x + bat_icon_w/2, bat_icon_y + bat_icon_h/2)
                    bolt = QPainterPath()
                    painter.scale(bat_icon_h, bat_icon_h)
                    bolt.moveTo(0.12, -0.30)
                    bolt.lineTo(-0.18, 0.045)
                    bolt.lineTo(-0.025, 0.045)
                    bolt.lineTo(-0.10, 0.30)
                    bolt.lineTo(0.18, -0.055)
                    bolt.lineTo(0.035, -0.055)
                    bolt.closeSubpath()
                    # Reverse the ink over the filled portion as it crosses the bolt.
                    painter.fillPath(bolt, QColor(fill))
                    filled_edge = (fill_margin + fill_w - bat_icon_w / 2) / bat_icon_h
                    if filled_edge > -0.18:
                        painter.setClipRect(QRectF(-0.2, -0.31, filled_edge + 0.2, 0.62),
                                            Qt.ClipOperation.IntersectClip)
                        painter.fillPath(bolt, QColor(track))
                    painter.restore()
                    
                painter.setFont(font_info)
                painter.setPen(QColor(230, 235, 240))
                painter.drawText(QPointF(bat_text_x, baseline), bat_text)

    # ==========================================
    # DESIGN 3: DINO GAME CLOCK
    # ==========================================
    def draw_dino_time(self, painter, bounds):
        hour, minute, _ = self.get_time_strings(self.target_time)
        current = f"{hour:>2}:{minute}"
        previous = current
        progress = 1.0
        if self.dino_roll_started is not None:
            elapsed = time.monotonic() - self.dino_roll_started
            if elapsed < 0.42:
                hour, minute, _ = self.get_time_strings(self.dino_roll_from)
                previous = f"{hour:>2}:{minute}"
                phase = max(0.0, elapsed / 0.42)
                progress = phase * phase * (3 - 2 * phase)
            else:
                self.dino_roll_started = None

        metrics = painter.fontMetrics()
        digit = max(metrics.horizontalAdvance(c) for c in "0123456789")
        colon = metrics.horizontalAdvance(":")
        first = digit * ((previous[0] != " ") * (1 - progress) + (current[0] != " ") * progress)
        x = bounds.center().x() - (first + 3 * digit + colon) / 2
        flags = Qt.AlignmentFlag.AlignHCenter | Qt.AlignmentFlag.AlignTop
        for index, (old, new) in enumerate(zip(previous, current)):
            width = colon if new == ":" else digit
            cell = QRectF(x, bounds.top(), width, bounds.height())
            if index == 0:
                cell.translate(first - width, 0)
            if old == new:
                if new != " ":
                    painter.drawText(cell, flags, new)
            else:
                painter.save()
                painter.setClipRect(bounds, Qt.ClipOperation.IntersectClip)
                distance = bounds.height()
                painter.drawText(cell.translated(0, progress * distance), flags, old)
                painter.drawText(cell.translated(0, (progress - 1) * distance), flags, new)
                painter.restore()
            x += first if index == 0 else width

    def draw_dino_style(self, painter, w, h):
        h_eff = max(1, min(h, int(w * 9 / 16)))
        base_size = int(h_eff * 0.18)
        scaled_size = min(int(base_size * (self.clock_scales[str(self.clock_style)] / 0.45)), max(16, int(w * 0.16)))
        font_time = QFont([self.dino_font, "Bungee", "Arial Black"])
        font_time.setPixelSize(scaled_size)
        font_time.setWeight(QFont.Weight.Bold)
        font_time.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
        font_time.setHintingPreference(QFont.HintingPreference.PreferVerticalHinting)
        
        painter.setFont(font_time)
        painter.setPen(QColor(255, 255, 255))
        time_rect = QRectF(0, h * 0.05, w, scaled_size * 1.2)
        self.draw_dino_time(painter, time_rect)
        
        caption = QDate.currentDate().toString("dddd, d MMMM")
        dpr = painter.device().devicePixelRatioF()
        pixels = max(1, round(h * 0.025 * self.clock_scales["2"] / 0.45 * dpr))
        key = (caption, pixels, dpr)
        if getattr(self, "_dino_caption_key", None) != key:
            font = QFont(["Segoe UI Variable Text", "Segoe UI", "Arial", "sans-serif"])
            font.setPixelSize(pixels)
            font.setWeight(QFont.Weight.DemiBold)
            font.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
            font.setHintingPreference(QFont.HintingPreference.PreferVerticalHinting)
            metrics = QFontMetricsF(font)
            ink = metrics.tightBoundingRect(caption).toAlignedRect()
            image = QImage(ink.width() + 4, ink.height() + 4, QImage.Format.Format_ARGB32_Premultiplied)
            image.fill(Qt.GlobalColor.transparent)
            raster = QPainter(image)
            raster.setRenderHint(QPainter.RenderHint.TextAntialiasing)
            raster.setFont(font)
            raster.setPen(QColor(245, 248, 252))
            raster.drawText(QPointF(2 - ink.left(), 2 - ink.top()), caption)
            raster.end()
            image.setDevicePixelRatio(dpr)
            self._dino_caption = image
            self._dino_caption_offset = round(metrics.ascent()) + ink.top() - 2
            self._dino_caption_key = key
        caption_x = round((w * dpr - self._dino_caption.width()) / 2) / dpr
        caption_y = (round((h * 0.05 + scaled_size * 1.30) * dpr) + self._dino_caption_offset) / dpr
        painter.drawImage(QPointF(caption_x, caption_y), self._dino_caption)

        if self.dino_sound:
            painter.setPen(QColor(100, 100, 100))
            painter.setFont(QFont("Segoe UI", 12))
            painter.drawText(QRectF(w - 100, 20, 80, 30), Qt.AlignmentFlag.AlignRight, "Sound: ON")
            
        ground_y = h * 0.95
        
        dino_x = w * 0.2
        dino_w = 44
        dino_h = 47
        
        if not self.sprite_pixmap.isNull():
            # Draw ground
            ground_rect = QRectF(2, 54, 1200, 12)
            gx = self.ground_x
            while gx < w:
                painter.drawPixmap(QRectF(gx, ground_y - 10, 1200, 12), self.sprite_pixmap, ground_rect)
                gx += 1200
                
            # Draw clouds
            cloud_rect = QRectF(86, 2, 46, 14)
            for c in self.dino_clouds:
                painter.drawPixmap(QRectF(c['x'], c['y'], 46, 14), self.sprite_pixmap, cloud_rect)
                
            dino_w = 44
            dino_h = 47
            if getattr(self, "character_type", "dino") == "custom" and getattr(self, "custom_char_pixmap", None) and not self.custom_char_pixmap.isNull():
                orig_w = self.custom_char_pixmap.width()
                orig_h = self.custom_char_pixmap.height()
                target_h = 47
                target_w = max(20, min(65, int(orig_w * (target_h / orig_h)))) if orig_h > 0 else 44
                char_x = dino_x + (dino_w - target_w) / 2
                target_rect = QRectF(char_x, ground_y - self.dino_y - target_h, target_w, target_h)
                painter.drawPixmap(target_rect, self.custom_char_pixmap, QRectF(self.custom_char_pixmap.rect()))
            else:
                if self.dino_y > 0:
                    dino_rect = QRectF(848, 2, 44, 47) 
                else:
                    if self.dino_frame < 10:
                        dino_rect = QRectF(936, 2, 44, 47) 
                    else:
                        dino_rect = QRectF(980, 2, 44, 47)
                        
                target_rect = QRectF(dino_x, ground_y - self.dino_y - dino_h, dino_w, dino_h)
                painter.drawPixmap(target_rect, self.sprite_pixmap, dino_rect)
            
            for obs in self.dino_obstacles:
                t = obs.get('type', 'large1')
                if t == 'crow':
                    if (self.dino_frame // 10) % 2 == 0:
                        obs_rect = QRectF(134, 2, 46, 40)
                    else:
                        obs_rect = QRectF(180, 2, 46, 40)
                    obs_target = QRectF(obs['x'], ground_y - obs.get('y_off', 0) - obs['h'], obs['w'], obs['h'])
                else:
                    if t == 'small1': obs_rect = QRectF(228, 2, 17, 35)
                    elif t == 'small2': obs_rect = QRectF(228, 2, 34, 35)
                    elif t == 'small3': obs_rect = QRectF(228, 2, 51, 35)
                    elif t == 'large1': obs_rect = QRectF(332, 2, 25, 50)
                    elif t == 'large2': obs_rect = QRectF(332, 2, 50, 50)
                    elif t == 'large3': obs_rect = QRectF(332, 2, 75, 50)
                    else: obs_rect = QRectF(332, 2, 25, 50)
                    obs_target = QRectF(obs['x'], ground_y - obs['h'], obs['w'], obs['h'])
                
                painter.drawPixmap(obs_target, self.sprite_pixmap, obs_rect)
            
        if self.dino_dead:
            font_dead = QFont(["Google Sans", "Segoe UI"])
            font_dead.setPixelSize(24)
            font_dead.setWeight(QFont.Weight.Bold)
            font_dead.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
            font_dead.setHintingPreference(QFont.HintingPreference.PreferVerticalHinting)
            painter.setFont(font_dead)
            painter.setPen(QColor(255, 50, 50))
            painter.drawText(QRectF(0, ground_y - 150, w, 50), Qt.AlignmentFlag.AlignHCenter, "G A M E   O V E R")
            font_dead.setPixelSize(16)
            painter.setPen(QColor(150, 150, 150))
            painter.drawText(QRectF(0, ground_y - 100, w, 50), Qt.AlignmentFlag.AlignHCenter, "Press SPACE to restart")

    # ==========================================
    # AMBIENT ORBS & MAIN PAINT EVENT
    # ==========================================
    def draw_ambient_orb(self, painter, w, h, duration, start_x, start_y, start_size, end_x, end_y, end_size, color):
        if self.bg_opacity <= 0.0:
            return 
            
        phase = (math.sin(self.time_elapsed * (math.pi / duration) - (math.pi / 2)) + 1) / 2.0
        current_x = start_x + (end_x - start_x) * phase
        current_y = start_y + (end_y - start_y) * phase
        current_size = start_size + (end_size - start_size) * phase
        
        current_alpha = int(color.alpha() * self.bg_opacity)
        
        grad = QRadialGradient(current_x, current_y, current_size / 2)
        grad.setColorAt(0.0, QColor(color.red(), color.green(), color.blue(), current_alpha))
        grad.setColorAt(1.0, QColor(color.red(), color.green(), color.blue(), 0))
        
        painter.setBrush(grad)
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawRect(QRectF(current_x - current_size/2, current_y - current_size/2, current_size, current_size))

    def render_clock_canvas(self, painter, w, h, clip_preview=True):
        if self.preview_mode and clip_preview:
            clip_path = QPainterPath()
            clip_path.addRoundedRect(QRectF(0, 0, w, h), 12, 12)
            painter.setClipPath(clip_path)

        painter.fillRect(QRectF(0, 0, w, h), QColor(0, 0, 0))
        
        shift_orbs = self.clock_style == AMBIENT_ONLY and self.pixel_shift
        if shift_orbs:
            scale = 0.4 if self.preview_mode else 1.0
            drift = time.monotonic() - self.pixel_shift_epoch
            painter.save()
            painter.translate(math.sin(drift * 0.04) * 8 * scale,
                              math.cos(drift * 0.025) * 6 * scale)
        self.update_orb_colors()
        colors = tuple(QColor(color) for color in self.orb_colors)
        for color, opacity in zip(colors, (76, 76, 127)):
            color.setAlpha(opacity)
        self.draw_ambient_orb(
            painter, w, h, duration=12.0,
            start_x=0.45*w, start_y=0.25*h + 0.15*w, start_size=0.30*w,
            end_x=0.70*w, end_y=-0.10*h + 0.40*w, end_size=0.80*w,
            color=colors[0] 
        )
        self.draw_ambient_orb(
            painter, w, h, duration=11.5,
            start_x=0.55*w, start_y=0.30*h + 0.10*w, start_size=0.20*w,
            end_x=0.40*w, end_y=-0.10*h + 0.40*w, end_size=0.80*w,
            color=colors[1] 
        )
        self.draw_ambient_orb(
            painter, w, h, duration=15.0,
            start_x=0.45*w, start_y=0.30*h + 0.10*w, start_size=0.20*w,
            end_x=0.40*w, end_y=-0.50*h + 0.60*w, end_size=1.20*w,
            color=colors[2] 
        )
        
        if shift_orbs:
            painter.restore()

        if self.clock_style != AMBIENT_ONLY:
            mode_elapsed = time.monotonic() - getattr(self, "_mode_fade_started", -10.0)
            in_transition = 0.0 <= mode_elapsed < 0.18
            painter.save()
            if in_transition:
                t = mode_elapsed / 0.18
                eased = 1.0 - (1.0 - t) ** 3
                painter.setOpacity(max(0.0, min(1.0, eased)))
                painter.translate((1.0 - eased) * 10.0 * getattr(self, "_mode_slide_dir", 1), 0.0)
            if self.pixel_shift:
                mult = 0.4 if self.preview_mode else 1.0
                drift_seconds = time.monotonic() - self.pixel_shift_epoch
                shift_x = int(round(math.sin(drift_seconds * 0.04) * (8.0 * mult)))
                shift_y = int(round(math.cos(drift_seconds * 0.025) * (6.0 * mult)))
                painter.translate(shift_x, shift_y)
            if self.clock_style == 0:
                self.draw_flipclock_style(painter, w, h)
            elif self.clock_style == 1:
                self.draw_rotary_style(painter, w, h)
            else:
                self.draw_dino_style(painter, w, h)
            painter.restore()
            
        # Apply brightness overlay
        if self.brightness < 100:
            overlay_alpha = 255 - int((self.brightness / 100.0) * 255)
            painter.fillRect(QRectF(0, 0, w, h), QColor(0, 0, 0, overlay_alpha))

    def paintEvent(self, event):
        surface=getattr(self,'_gpu_surface',None)
        if surface is not None and surface.isValid():return
        w = self.width()
        h = self.height()
        if w <= 0 or h <= 0:
            return
        p_screen = QPainter(self)
        p_screen.setRenderHint(QPainter.RenderHint.Antialiasing)
        p_screen.setRenderHint(QPainter.RenderHint.TextAntialiasing)
        p_screen.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform)
        self.render_clock_canvas(p_screen, w, h)
        p_screen.end()

    def keyPressEvent(self, event):
        if getattr(self, 'studio_mode', False):
            event.ignore()
            return

        if hasattr(self, 'anim_timer') and hasattr(self, 'target_frame_interval'):
            self.anim_timer.setInterval(self.target_frame_interval)

        media_keys = [Qt.Key.Key_MediaPlay, Qt.Key.Key_MediaStop, Qt.Key.Key_MediaPrevious, Qt.Key.Key_MediaNext, Qt.Key.Key_VolumeUp, Qt.Key.Key_VolumeDown, Qt.Key.Key_VolumeMute, Qt.Key.Key_MediaPause, Qt.Key.Key_MediaTogglePlayPause]
        if self.ignore_media_keys and event.key() in media_keys:
            return
            
        if self.strict_exit and event.key() == Qt.Key.Key_Z and (event.modifiers() & Qt.KeyboardModifier.ControlModifier):
            if not self.preview_mode:
                self._allow_locked_close = True
                app = QApplication.instance()
                if app is not None:
                    for w in list(app.topLevelWidgets()):
                        if isinstance(w, CrispAestheticFlipClock) and not w.preview_mode and not getattr(w, "studio_mode", False):
                            w._allow_locked_close = True
                self.close()
            return
            
        if self.clock_style == AMBIENT_ONLY and event.key() in (
            Qt.Key.Key_Equal, Qt.Key.Key_Plus, Qt.Key.Key_Minus
        ):
            event.accept()
            return

        def _sync_siblings(action):
            if self.preview_mode:
                return
            app = QApplication.instance()
            if app is None:
                return
            for w in list(app.topLevelWidgets()):
                if w is not self and isinstance(w, CrispAestheticFlipClock) and not w.preview_mode and not getattr(w, "studio_mode", False):
                    action(w)
                    w.update()

        if event.key() == Qt.Key.Key_Equal or event.key() == Qt.Key.Key_Plus:
            new_scale = min(0.95, self.clock_scales[str(self.clock_style)] + 0.05)
            self.clock_scales[str(self.clock_style)] = new_scale
            _sync_siblings(lambda w: w.clock_scales.__setitem__(str(w.clock_style), new_scale))
            self.update()
            self.save_live_config()
        elif event.key() == Qt.Key.Key_Minus:
            new_scale = max(0.15, self.clock_scales[str(self.clock_style)] - 0.05)
            self.clock_scales[str(self.clock_style)] = new_scale
            _sync_siblings(lambda w: w.clock_scales.__setitem__(str(w.clock_style), new_scale))
            self.update()
            self.save_live_config()
        elif event.key() == Qt.Key.Key_Up or event.key() == Qt.Key.Key_Down:
            next_style = (self.clock_style + (1 if event.key() == Qt.Key.Key_Up else -1)) % len(MODE_NAMES)
            self.select_style(next_style)
            _sync_siblings(lambda w: w.select_style(next_style))
            self.update()
            self.save_live_config()
        elif event.key() in (Qt.Key.Key_Space, Qt.Key.Key_F23):
            if self.clock_style == 2 and self.dino_dead:
                self.dino_dead = False
                self.dino_obstacles = []
                self.dino_timer_msec = 0
            elif not event.isAutoRepeat():
                self.toggle_ambient()
                _sync_siblings(lambda w: w.toggle_ambient())
                self.save_live_config()
        elif self.enable_win_key and event.key() in (Qt.Key.Key_Meta, Qt.Key.Key_Super_L, Qt.Key.Key_Super_R):
            event.accept()
            return
        else:
            if not self.strict_exit and not self.preview_mode:
                self.close()

    def mouseMoveEvent(self, event):
        if getattr(self, 'studio_mode', False):
            if hasattr(self.parent(), 'handle_canvas_mouse_move'):
                self.parent().handle_canvas_mouse_move(event)
            return
        if self.preview_mode: return
        if self.strict_exit: return
        if self.last_pos is None:
            self.last_pos = event.pos()
            return
        diff = event.pos() - self.last_pos
        if abs(diff.x()) > 5 or abs(diff.y()) > 5:
            self.close()

    def mousePressEvent(self, event):
        if getattr(self, 'studio_mode', False):
            if hasattr(self.parent(), 'handle_canvas_mouse_press'):
                self.parent().handle_canvas_mouse_press(event)
            return
        if self.preview_mode: return
        if self.strict_exit: return
        self.close()

    def wheelEvent(self, event):
        if self.preview_mode and self.clock_style != AMBIENT_ONLY:
            delta = event.angleDelta().y()
            if delta != 0:
                step = 0.05 if delta > 0 else -0.05
                style_key = str(self.clock_style)
                current_scale = self.clock_scales.get(style_key, 0.45)
                new_scale = max(0.15, min(0.95, round(current_scale + step, 2)))
                self.clock_scales[style_key] = new_scale
                self.update()
                if callable(getattr(self, 'scale_callback', None)):
                    self.scale_callback(int(new_scale * 100))
                event.accept()
                return
        super().wheelEvent(event)


import urllib.request
import urllib.error
import threading
import json
import traceback

class WeatherWorker(QThread):
    weather_updated = pyqtSignal(dict)
    LOCATION_TTL_S = 6 * 3600
    CACHE_MAX_AGE_S = 6 * 3600

    def __init__(self, parent, cache_path=None):
        super().__init__(parent)
        self.cache_path = cache_path or os.path.join(get_app_config_dir(), "weather_cache.json")
        self.reading = None
        self.next_attempt = 0.0
        self._cache = {}
        self.weather_updated.connect(self.store_reading)
        self._load_cached()

    @staticmethod
    def _weather_category(code):
        if code in (0, 1, 2):
            return 0
        if code in (3, 45, 48):
            return 1
        if code in (71, 73, 75, 77, 85, 86):
            return 3
        if code in (95, 96, 99):
            return 4
        return 2

    @classmethod
    def _is_forecast_volatile(cls, current_temp, current_code, hourly, now_ts=None):
        now_s = time.time() if now_ts is None else float(now_ts)
        cur_cat = cls._weather_category(current_code)
        for slot in hourly or ():
            slot_t = float(slot.get("stamp", 0))
            if not (now_s + 1200 <= slot_t <= now_s + 14400):
                continue
            if abs(float(slot.get("temp", current_temp)) - current_temp) >= 2.5:
                return True
            if cls._weather_category(int(slot.get("code", current_code))) != cur_cat:
                return True
        return False

    @staticmethod
    def compute_cadence_seconds(volatile=False):
        bat = read_battery_status()
        on_ac = is_on_ac_power()
        if bat is not None:
            pct, charging, power_save = bat
            if power_save or (not charging and not on_ac and pct <= 20):
                return 4 * 3600
        if on_ac:
            return 900 if volatile else 1800
        return 2700 if volatile else 5400

    def _resolve_cached_reading(self, now_ts=None):
        now_s = time.time() if now_ts is None else float(now_ts)
        cached = self._cache.get("reading")
        if not isinstance(cached, dict):
            return None
        try:
            stamp = float(cached["stamp"])
            temp = float(cached["temp"])
            code = int(cached["code"])
            day = bool(cached["day"])
        except (KeyError, TypeError, ValueError):
            return None
        age = now_s - stamp
        if age < -900 or age > self.CACHE_MAX_AGE_S:
            return None
        if age <= 3600:
            return dict(temp=temp, code=code, day=day, stamp=stamp)
        best_slot, best_diff = None, 3601.0
        for slot in self._cache.get("hourly") or ():
            try:
                slot_t = float(slot["stamp"])
                diff = abs(slot_t - now_s)
                if diff <= 3600 and diff < best_diff:
                    best_diff = diff
                    best_slot = dict(
                        temp=float(slot["temp"]),
                        code=int(slot["code"]),
                        day=bool(slot["day"]),
                        stamp=slot_t,
                    )
            except (KeyError, TypeError, ValueError):
                continue
        return best_slot

    def _load_cached(self):
        if not self.cache_path or not os.path.exists(self.cache_path):
            return
        try:
            with open(self.cache_path, "r", encoding="utf-8") as f:
                data = json.load(f)
            if isinstance(data, dict):
                self._cache = data
        except Exception:
            self._cache = {}
            return
        resolved = self._resolve_cached_reading()
        if resolved is not None:
            self.reading = resolved
            volatile = bool(self._cache.get("volatile", False))
            cadence = self.compute_cadence_seconds(volatile)
            age = max(0.0, time.time() - float(self._cache.get("reading", {}).get("stamp", 0) or 0))
            if age < cadence:
                self.next_attempt = time.monotonic() + (cadence - age)

    def refresh_if_due(self):
        if self._cache:
            resolved = self._resolve_cached_reading()
            if resolved is not None and (self.reading is None or resolved["stamp"] != self.reading.get("stamp")):
                self.reading = resolved
        now = time.monotonic()
        if now >= self.next_attempt and not self.isRunning():
            self.next_attempt = now + 300
            self.start()

    def store_reading(self, reading):
        self.reading = reading
        volatile = bool(reading.get("volatile", self._cache.get("volatile", False)))
        self.next_attempt = time.monotonic() + self.compute_cadence_seconds(volatile)

    def wait_for_completion(self):
        self.wait()

    def run(self):
        try:
            def fetch(url):
                req = urllib.request.Request(url, headers={"User-Agent": f"Dinoscreener/{APP_VERSION.lstrip('v')}"})
                with urllib.request.urlopen(req, timeout=5) as response:
                    return json.load(response)

            now_s = time.time()
            lat = self._cache.get("lat")
            lon = self._cache.get("lon")
            loc_stamp = float(self._cache.get("loc_stamp") or 0.0)
            if not (isinstance(lat, (int, float)) and isinstance(lon, (int, float)) and (now_s - loc_stamp) < self.LOCATION_TTL_S):
                location = fetch("https://ipinfo.io/json")
                lat, lon = map(float, location["loc"].split(","))
                if not (-90 <= lat <= 90 and -180 <= lon <= 180):
                    return
                loc_stamp = now_s

            url = (
                f"https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}"
                "&current=temperature_2m,weather_code,is_day"
                "&hourly=temperature_2m,weather_code,is_day&forecast_hours=8&timeformat=unixtime"
            )
            payload = fetch(url)
            current = payload["current"]
            temp = float(current["temperature_2m"])
            code = int(current["weather_code"])
            day = bool(current.get("is_day", True))
            stamp = float(current["time"])
            if not (math.isfinite(temp) and -900 <= now_s - stamp <= 3600):
                return

            hourly_slots = []
            hourly = payload.get("hourly") or {}
            times = hourly.get("time") or []
            temps = hourly.get("temperature_2m") or []
            codes = hourly.get("weather_code") or []
            days = hourly.get("is_day") or [True] * len(times)
            for t_val, tmp_val, c_val, d_val in zip(times, temps, codes, days):
                try:
                    hourly_slots.append(dict(
                        stamp=float(t_val),
                        temp=float(tmp_val),
                        code=int(c_val),
                        day=bool(d_val),
                    ))
                except (TypeError, ValueError):
                    continue

            volatile = self._is_forecast_volatile(temp, code, hourly_slots, now_ts=now_s)
            reading = dict(temp=temp, code=code, day=day, stamp=stamp, volatile=volatile)
            self._cache = {
                "lat": lat,
                "lon": lon,
                "loc_stamp": loc_stamp,
                "reading": {"temp": temp, "code": code, "day": day, "stamp": stamp},
                "hourly": hourly_slots,
                "volatile": volatile,
            }
            try:
                write_json_atomic(self.cache_path, self._cache)
            except OSError:
                pass
            self.weather_updated.emit(reading)
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            return

class SpatialStageFrame(QFrame):
    def __init__(self, parent=None):
        super().__init__(parent)
        self.setObjectName("spatialStage")
        self.setAutoFillBackground(False)
        self.setStyleSheet("QFrame#spatialStage { background: transparent; border: none; }")

    def resizeEvent(self, event):
        super().resizeEvent(event)
        outline = QPainterPath()
        outline.addRoundedRect(QRectF(self.rect()), 20, 20)
        self.setMask(QRegion(outline.toFillPolygon().toPolygon()))
        
    def set_stage_theme(self, clock_style, accent_hex):
        pass
        
    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        w = self.width()
        h = self.height()
        
        # Deep black true screensaver display
        painter.setBrush(QColor(27, 29, 32))
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawRoundedRect(QRectF(0, 0, w, h), 20, 20)
        
        # Subtle glass specular border
        border_pen = QPen(QColor(255, 255, 255, 25), 1)
        painter.setPen(border_pen)
        painter.setBrush(Qt.BrushStyle.NoBrush)
        painter.drawRoundedRect(QRectF(0.5, 0.5, w - 1, h - 1), 20, 20)


def get_windows_accent_color():
    """Keep the demo's chosen slate accent independent of the Windows theme."""
    return "#92A4B8"


def get_system_windows_accent_color(fallback="#0078D4"):
    """Read the user's active Windows system accent color for the Rotary preset swatch."""
    if sys.platform != "win32":
        return fallback
    try:
        import winreg
        for subkey, value_name, is_abgr in (
            (r"Software\Microsoft\Windows\DWM", "AccentColor", True),
            (r"Software\Microsoft\Windows\CurrentVersion\Explorer\Accent", "AccentColorMenu", True),
            (r"Software\Microsoft\Windows\DWM", "ColorizationColor", False),
        ):
            try:
                with winreg.OpenKey(winreg.HKEY_CURRENT_USER, subkey) as key:
                    val, _ = winreg.QueryValueEx(key, value_name)
                if isinstance(val, int):
                    if is_abgr:
                        r, g, b = val & 0xFF, (val >> 8) & 0xFF, (val >> 16) & 0xFF
                    else:
                        r, g, b = (val >> 16) & 0xFF, (val >> 8) & 0xFF, val & 0xFF
                    col = QColor(r, g, b)
                    if col.lightnessF() < 0.35:
                        h, s, _, a = col.getHslF()
                        col = QColor.fromHslF(max(0.0, h), max(0.0, s), 0.42, a)
                    return col.name().upper()
            except OSError:
                continue
    except Exception:
        pass
    return fallback


if sys.platform == "win32":
    class DWM_MARGINS(ctypes.Structure):
        _fields_ = [
            ("cxLeftWidth", ctypes.c_int),
            ("cxRightWidth", ctypes.c_int),
            ("cyTopHeight", ctypes.c_int),
            ("cyBottomHeight", ctypes.c_int),
        ]


def apply_windows_dwm_effects(dialog):
    """
    Enables Windows 11 DWM dark titlebar, Mica / Acrylic backdrop, and glass frame extension.
    Gracefully falls back on older Windows builds or unsupported platforms without crashing.
    Returns True if DWM backdrop/blur was successfully enabled, False otherwise.
    """
    if sys.platform != "win32":
        return False
        
    try:
        # Pre-set Qt translucency flags so DirectComposition surface is initialized with alpha
        dialog.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        dialog.setAttribute(Qt.WidgetAttribute.WA_StyledBackground, True)
        hwnd = int(dialog.winId())
        if not hwnd:
            dialog.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, False)
            return False
            
        dwmapi = ctypes.windll.dwmapi
        # Explicit pointer-sized HWND signatures for 64-bit builds.
        dwmapi.DwmSetWindowAttribute.argtypes = [ctypes.c_void_p, ctypes.c_uint, ctypes.c_void_p, ctypes.c_uint]
        dwmapi.DwmSetWindowAttribute.restype = ctypes.c_long
        dwmapi.DwmExtendFrameIntoClientArea.argtypes = [ctypes.c_void_p, ctypes.POINTER(DWM_MARGINS)]
        dwmapi.DwmExtendFrameIntoClientArea.restype = ctypes.c_long
        
        # 1. Enable Windows 11 Dark Mode Titlebar & Frame (DWMWA_USE_IMMERSIVE_DARK_MODE = 20)
        dark_mode = ctypes.c_int(1)
        dwmapi.DwmSetWindowAttribute(
            hwnd, 20, ctypes.byref(dark_mode), ctypes.sizeof(dark_mode)
        )
        
        # 2. Apply Mica / Acrylic System Backdrop (Windows 11 22H2+ / Build 22621+):
        # DWMWA_SYSTEMBACKDROP_TYPE = 38
        # DWMSBT_MAINWINDOW = 2 (Mica), DWMSBT_TABBEDWINDOW = 4 (Mica Alt), DWMSBT_TRANSIENTWINDOW = 3 (Acrylic)
        applied_backdrop = False
        for backdrop_val in (3, 2, 4):
            backdrop_type = ctypes.c_int(backdrop_val)
            res = dwmapi.DwmSetWindowAttribute(
                hwnd, 38, ctypes.byref(backdrop_type), ctypes.sizeof(backdrop_type)
            )
            if res == 0:
                applied_backdrop = True
                break
                
        # Some compositor customizers acknowledge Acrylic but substitute Mica.
        # Use the window accent blur only in that case, without CPU image effects.
        if applied_backdrop:
            backdrop = ctypes.c_int()
            get_backdrop = dwmapi.DwmGetWindowAttribute
            get_backdrop.argtypes = [ctypes.c_void_p, ctypes.c_uint, ctypes.c_void_p, ctypes.c_uint]
            get_backdrop.restype = ctypes.c_long
            if get_backdrop(hwnd, 38, ctypes.byref(backdrop), ctypes.sizeof(backdrop)) == 0 and backdrop.value != 3:
                class AccentPolicy(ctypes.Structure):
                    _fields_ = [('state', ctypes.c_int), ('flags', ctypes.c_int),
                                ('color', ctypes.c_uint), ('animation', ctypes.c_int)]

                class CompositionData(ctypes.Structure):
                    _fields_ = [('attribute', ctypes.c_int), ('data', ctypes.c_void_p),
                                ('size', ctypes.c_size_t)]

                set_composition = getattr(ctypes.windll.user32, 'SetWindowCompositionAttribute', None)
                if set_composition is not None:
                    set_composition.argtypes = [ctypes.c_void_p, ctypes.POINTER(CompositionData)]
                    set_composition.restype = ctypes.c_int
                    policy = AccentPolicy(4, 0, 0x66121212, 0)
                    data = CompositionData(19, ctypes.addressof(policy), ctypes.sizeof(policy))
                    dialog._accent_blur_active = bool(set_composition(hwnd, ctypes.byref(data)))

        # Fallback for Windows 11 21H2 (Build 22000)
        if not applied_backdrop:
            mica_val = ctypes.c_int(1)
            res_mica = dwmapi.DwmSetWindowAttribute(
                hwnd, 1029, ctypes.byref(mica_val), ctypes.sizeof(mica_val)
            )
            if res_mica == 0:
                applied_backdrop = True
                
        # 3. Extend the system backdrop across the client area; no external blur tool needed
        margins = DWM_MARGINS(-1, -1, -1, -1)
        res_frame = dwmapi.DwmExtendFrameIntoClientArea(hwnd, ctypes.byref(margins))
        
        if applied_backdrop and res_frame == 0:
            return True
            
        dialog.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, False)
        return False
    except Exception:
        try:
            dialog.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, False)
        except Exception:
            pass
        return False


def get_color_variants(hex_color):
    hex_clean = hex_color.lstrip('#')
    r, g, b = tuple(int(hex_clean[i:i+2], 16) for i in (0, 2, 4))
    lum = 0.299 * r + 0.587 * g + 0.114 * b
    text_color = "#111111" if lum > 140 else "#FFFFFF"
    
    if lum > 140:
        hover_r, hover_g, hover_b = max(0, r - 20), max(0, g - 20), max(0, b - 20)
        press_r, press_g, press_b = max(0, r - 35), max(0, g - 35), max(0, b - 35)
    else:
        hover_r, hover_g, hover_b = min(255, r + 25), min(255, g + 25), min(255, b + 25)
        press_r, press_g, press_b = max(0, r - 25), max(0, g - 25), max(0, b - 25)
        
    hover_hex = f"#{hover_r:02x}{hover_g:02x}{hover_b:02x}"
    press_hex = f"#{press_r:02x}{press_g:02x}{press_b:02x}"
    return text_color, hover_hex, press_hex


def get_or_create_check_icon(color_hex="#FFFFFF"):
    import tempfile
    clean_col = color_hex.replace("#", "")
    temp_path = os.path.join(tempfile.gettempdir(), f"dinoscreener_chk_{clean_col}_v2.png").replace("\\", "/")
    if not os.path.exists(temp_path):
        from PyQt6.QtGui import QImage, QPainter, QPen, QColor, QPainterPath
        from PyQt6.QtCore import Qt, QPointF
        
        img = QImage(72, 72, QImage.Format.Format_ARGB32_Premultiplied)
        img.fill(Qt.GlobalColor.transparent)
        p = QPainter(img)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        pen = QPen(QColor(color_hex))
        pen.setWidthF(8.0)
        pen.setCapStyle(Qt.PenCapStyle.RoundCap)
        pen.setJoinStyle(Qt.PenJoinStyle.RoundJoin)
        p.setPen(pen)
        
        path = QPainterPath()
        path.moveTo(QPointF(14.0, 37.0))
        path.lineTo(QPointF(29.0, 52.0))
        path.lineTo(QPointF(58.0, 19.0))
        p.drawPath(path)
        p.end()
        try:
            img.save(temp_path, "PNG")
        except Exception:
            pass
    return temp_path


def get_or_create_chevron_icon():
    import tempfile
    temp_path = os.path.join(tempfile.gettempdir(), "dinoscreener_chevron.svg").replace("\\", "/")
    svg_data = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24">
<path d="M6 9.5l6 5.5 6-5.5" fill="none" stroke="#B4C3D7" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/>
</svg>"""
    try:
        with open(temp_path, "w", encoding="utf-8") as f:
            f.write(svg_data)
    except Exception:
        pass
    return temp_path


_DUOTONE_ICON_CACHE = {}


def get_or_create_fullscreen_duotone_icon(accent_hex):
    accent_hex = "#92A4B8"
    cached = _DUOTONE_ICON_CACHE.get(("fs", accent_hex))
    if cached is not None:
        return cached
    import tempfile
    clean_col = accent_hex.replace("#", "")
    temp_path = os.path.join(tempfile.gettempdir(), f"dinoscreener_fs_duotone_{clean_col}.svg").replace("\\", "/")
    svg_data = f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24">
  <path d="M4 9V4h5M20 15v5h-5" fill="none" stroke="{accent_hex}" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/>
  <path d="M15 4h5v5M9 20H4v-5" fill="none" stroke="#FFFFFF" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/>
  <rect x="10.5" y="10.5" width="3" height="3" rx="0.8" fill="{accent_hex}"/>
</svg>"""
    try:
        with open(temp_path, "w", encoding="utf-8") as f:
            f.write(svg_data)
    except Exception:
        pass
    icon = QIcon(temp_path)
    for sz in [20, 24, 32, 40, 48, 64]:
        pix = QPixmap(sz, sz)
        pix.fill(Qt.GlobalColor.transparent)
        p = QPainter(pix)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        accent_q = QColor(accent_hex)
        white_q = QColor(255, 255, 255, 240)
        s = sz / 24.0
        pen_acc = QPen(accent_q, 2.2 * s, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin)
        pen_w = QPen(white_q, 2.2 * s, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin)
        p.setPen(pen_acc)
        p.drawLine(QPointF(4 * s, 9 * s), QPointF(4 * s, 4 * s))
        p.drawLine(QPointF(4 * s, 4 * s), QPointF(9 * s, 4 * s))
        p.drawLine(QPointF(20 * s, 15 * s), QPointF(20 * s, 20 * s))
        p.drawLine(QPointF(20 * s, 20 * s), QPointF(15 * s, 20 * s))
        p.setPen(pen_w)
        p.drawLine(QPointF(15 * s, 4 * s), QPointF(20 * s, 4 * s))
        p.drawLine(QPointF(20 * s, 4 * s), QPointF(20 * s, 9 * s))
        p.drawLine(QPointF(9 * s, 20 * s), QPointF(4 * s, 20 * s))
        p.drawLine(QPointF(4 * s, 20 * s), QPointF(4 * s, 15 * s))
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(accent_q)
        p.drawRoundedRect(QRectF(10.5 * s, 10.5 * s, 3 * s, 3 * s), 0.8 * s, 0.8 * s)
        p.end()
        icon.addPixmap(pix)
    _DUOTONE_ICON_CACHE[("fs", accent_hex)] = icon
    return icon


def get_or_create_info_duotone_icon(accent_hex):
    accent_hex = "#92A4B8"
    cached = _DUOTONE_ICON_CACHE.get(("info", accent_hex))
    if cached is not None:
        return cached
    import tempfile
    clean_col = accent_hex.replace("#", "")
    temp_path = os.path.join(tempfile.gettempdir(), f"dinoscreener_info_duotone_{clean_col}.svg").replace("\\", "/")
    svg_data = f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24">
  <circle cx="12" cy="12" r="9.5" fill="{accent_hex}" fill-opacity="0.22" stroke="{accent_hex}" stroke-width="1.8"/>
  <circle cx="12" cy="7.8" r="1.3" fill="#FFFFFF"/>
  <line x1="12" y1="11" x2="12" y2="16.5" stroke="#FFFFFF" stroke-width="1.8" stroke-linecap="round"/>
</svg>"""
    try:
        with open(temp_path, "w", encoding="utf-8") as f:
            f.write(svg_data)
    except Exception:
        pass
    icon = QIcon(temp_path)
    for sz in [20, 24, 30, 40, 48, 64]:
        pix = QPixmap(sz, sz)
        pix.fill(Qt.GlobalColor.transparent)
        p = QPainter(pix)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        accent_q = QColor(accent_hex)
        accent_glow = QColor(accent_q.red(), accent_q.green(), accent_q.blue(), 55)
        white_q = QColor(255, 255, 255, 245)
        s = sz / 24.0
        p.setPen(QPen(accent_q, 1.8 * s))
        p.setBrush(QBrush(accent_glow))
        p.drawEllipse(QRectF(2.5 * s, 2.5 * s, 19 * s, 19 * s))
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(white_q)
        p.drawEllipse(QRectF(10.7 * s, 6.5 * s, 2.6 * s, 2.6 * s))
        p.setPen(QPen(white_q, 1.8 * s, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
        p.drawLine(QPointF(12 * s, 11 * s), QPointF(12 * s, 16.5 * s))
        p.end()
        icon.addPixmap(pix)
    _DUOTONE_ICON_CACHE[("info", accent_hex)] = icon
    return icon


def get_rounded_pixmap(src_path, size=38, radius=9, dpr=3.0):
    pix = QPixmap(src_path)
    if pix.isNull():
        return QPixmap()
    target_physical = int(size * dpr)
    scaled = pix.scaled(
        target_physical, 
        target_physical, 
        Qt.AspectRatioMode.KeepAspectRatio, 
        Qt.TransformationMode.SmoothTransformation
    )
    dest = QPixmap(target_physical, target_physical)
    dest.fill(Qt.GlobalColor.transparent)
    p = QPainter(dest)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
    p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
    path = QPainterPath()
    path.addRoundedRect(QRectF(0, 0, target_physical, target_physical), radius * dpr, radius * dpr)
    p.setClipPath(path)
    ox = (target_physical - scaled.width()) // 2
    oy = (target_physical - scaled.height()) // 2
    p.drawPixmap(ox, oy, scaled)
    p.end()
    dest.setDevicePixelRatio(dpr)
    return dest


class CollapsibleModeCapsule(QFrame):
    def __init__(self, win_accent="#0078D4", parent=None):
        super().__init__(parent)
        self.win_accent = win_accent
        self._current_mode = 0
        self._modes = list(zip(MODE_NAMES, range(len(MODE_NAMES))))
        self._is_expanded = False
        self._collapsed_width = 152
        segment_width, segment_height = 118, 30
        side_inset, vertical_inset, segment_gap = 7, 4, 4
        self._expanded_width = (
            len(MODE_NAMES) * segment_width + (len(MODE_NAMES) - 1) * segment_gap + 2 * side_inset
        )
        self._width = self._collapsed_width
        
        self.setFixedHeight(38)
        self.setFixedWidth(self._collapsed_width)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        
        self.setStyleSheet("QFrame#capsuleFrame { background: transparent; border: none; }")
        self.setObjectName("capsuleFrame")
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAutoFillBackground(False)
        
        self.stack = QStackedLayout(self)
        self.stack.setContentsMargins(0, 0, 0, 0)
        self.stack.setStackingMode(QStackedLayout.StackingMode.StackAll)
        
        # --- Page 0: Collapsed Pill View ---
        self.collapsed_view = QWidget()
        self.collapsed_view.setStyleSheet('background: transparent;')
        self.collapsed_view.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        col_layout = QHBoxLayout(self.collapsed_view)
        col_layout.setContentsMargins(18, 0, 18, 0)
        col_layout.setSpacing(0)
        
        # Center title (always 100% centered with symmetrical margins)
        self.lbl_mode_name = QLabel("Flip Clock")
        self.lbl_mode_name.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.lbl_mode_name.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_mode_name.setStyleSheet("""
            color: #FFFFFF;
            font-size: 11.5px;
            font-weight: 600;
            font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
            background: transparent;
        """)
        
        col_layout.addWidget(self.lbl_mode_name)
        self.stack.addWidget(self.collapsed_view)
        
        # --- Page 1: Expanded View (centered inner strip clipped symmetrically during transitions) ---
        self.expanded_page = QWidget()
        self.expanded_page.setFixedHeight(38)
        self.expanded_page.setStyleSheet('background: transparent;')
        self.expanded_view = QWidget(self.expanded_page)
        self.expanded_view.setFixedSize(self._expanded_width, 38)
        self.expanded_view.move((self.width() - self._expanded_width) // 2, 0)
        self.expanded_view.setStyleSheet('background: transparent;')
        exp_layout = QHBoxLayout(self.expanded_view)
        exp_layout.setContentsMargins(side_inset, vertical_inset, side_inset, vertical_inset)
        exp_layout.setSpacing(segment_gap)
        
        self.selection = QFrame(self.expanded_view)
        self.selection.setFixedSize(segment_width, segment_height)
        self.selection.setStyleSheet("background: rgba(210,218,228,0.12); border: 1px solid rgba(255,255,255,0.18); border-radius: 14px;")
        self.selection.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)
        self.selection.move(side_inset, vertical_inset)
        self.selection_slide = QPropertyAnimation(self.selection, b"pos", self)
        self.selection_slide.setDuration(195)
        self.selection_slide.setEasingCurve(QEasingCurve.Type.InOutSine)
        self.mode_buttons = []
        for label, idx in self._modes:
            btn = QPushButton(label)
            btn.setCheckable(True)
            btn.setFixedSize(segment_width, segment_height)
            btn.setFocusPolicy(Qt.FocusPolicy.NoFocus)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.setStyleSheet("""
                QPushButton {
                    background: transparent;
                    color: #A8A8A8;
                    border: 1px solid transparent;
                    border-radius: 14px;
                    font-size: 11.5px;
                    font-weight: 500;
                    outline: none;
                    font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
                }
                QPushButton:hover:!checked {
                    color: #FFFFFF;
                    background: rgba(255, 255, 255, 0.08);
                    border-radius: 14px;
                }
                QPushButton:checked {
                    background: transparent;
                    color: #92A4B8;
                    font-weight: 600;
                    border: 1px solid transparent;
                    border-radius: 14px;
                }
            """)
            btn.clicked.connect(lambda checked, i=idx: self.select_mode(i))
            exp_layout.addWidget(btn)
            self.mode_buttons.append(btn)
            
        self.stack.addWidget(self.expanded_page)
        self.stack.setCurrentIndex(0)
        self.expanded_page.setVisible(False)
        
        self._collapsed_opacity = QGraphicsOpacityEffect(self.collapsed_view)
        self.collapsed_view.setGraphicsEffect(self._collapsed_opacity)
        self._collapsed_opacity.setOpacity(1.0)
        self._collapsed_opacity.setEnabled(False)
        self.opacity_effect = QGraphicsOpacityEffect(self.expanded_view)
        self.expanded_view.setGraphicsEffect(self.opacity_effect)
        self.opacity_effect.setOpacity(1.0)
        self.opacity_effect.setEnabled(False)
        self._transition_glow_alpha = 1.0
        self.on_mode_changed = None
        self.on_width_changed = None
        self._anim_group = None
        self.set_current_mode(0)

    def paintEvent(self, event):
        super().paintEvent(event)
        if not getattr(self, 'studio_glass', False):
            panel = QPainter(self)
            panel.setRenderHint(QPainter.RenderHint.Antialiasing)
            panel.setPen(QPen(QColor(255,255,255,45),1))
            panel.setBrush(QColor(38,39,42,145 if self.underMouse() else 110))
            panel.drawRoundedRect(QRectF(self.rect()).adjusted(1,1,-1,-1),19,19)
            panel.end()
        if getattr(self, 'studio_glass', False):
            glass = QPainter(self)
            glass.setRenderHint(QPainter.RenderHint.Antialiasing)
            paint_frosted_surface(glass, self, 19)
            glass.end()
        
        glow_alpha = getattr(self, "_transition_glow_alpha", 0.0 if self._is_expanded else 1.0)
        if glow_alpha <= 0.01:
            return
            
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setOpacity(max(0.0, min(1.0, glow_alpha)))
        
        w = float(self.width())
        h = float(self.height())
        r = 19.0
        
        # Strictly clip to the pill's inner rounded boundary (1px inside the 1px border)
        clip_path = QPainterPath()
        clip_path.addRoundedRect(QRectF(1.0, 1.0, w - 2.0, h - 2.0), r - 1.0, r - 1.0)
        p.setClipPath(clip_path)
        
        # Soft periwinkle/accent hues
        c_peri = QColor("#92A4B8")
        c_acc = QColor(self.win_accent)
        c_core = QColor("#e0e7ff")
        
        arc_r = r - 1.8
        arc_d = arc_r * 2.0
        
        # Directional Visibility Logic:
        # idx 0 (Flip Clock): ONLY Right indicator
        # idx 1 (Rotary Clock): BOTH Left and Right indicators
        # idx 2 (Dino Runner): ONLY Left indicator
        show_left = self._current_mode > 0
        show_right = self._current_mode < AMBIENT_ONLY
        
        # Vertical gradient fading the top and bottom tips smoothly into transparency
        v_grad_bloom = QLinearGradient(0, 9, 0, 29)
        v_grad_bloom.setColorAt(0.0, QColor(c_peri.red(), c_peri.green(), c_peri.blue(), 0))
        v_grad_bloom.setColorAt(0.2, QColor(c_peri.red(), c_peri.green(), c_peri.blue(), 50))
        v_grad_bloom.setColorAt(0.5, QColor(c_peri.red(), c_peri.green(), c_peri.blue(), 85))
        v_grad_bloom.setColorAt(0.8, QColor(c_peri.red(), c_peri.green(), c_peri.blue(), 50))
        v_grad_bloom.setColorAt(1.0, QColor(c_peri.red(), c_peri.green(), c_peri.blue(), 0))
        
        v_grad_core = QLinearGradient(0, 11, 0, 27)
        v_grad_core.setColorAt(0.0, QColor(c_core.red(), c_core.green(), c_core.blue(), 0))
        v_grad_core.setColorAt(0.3, QColor(c_core.red(), c_core.green(), c_core.blue(), 110))
        v_grad_core.setColorAt(0.5, QColor(c_core.red(), c_core.green(), c_core.blue(), 160))
        v_grad_core.setColorAt(0.7, QColor(c_core.red(), c_core.green(), c_core.blue(), 110))
        v_grad_core.setColorAt(1.0, QColor(c_core.red(), c_core.green(), c_core.blue(), 0))

        if show_left:
            # 1. Subtle radial aura
            grad_l = QRadialGradient(QPointF(1.0, h / 2.0), 12.0)
            grad_l.setColorAt(0.0, QColor(c_peri.red(), c_peri.green(), c_peri.blue(), 45))
            grad_l.setColorAt(0.5, QColor(c_acc.red(), c_acc.green(), c_acc.blue(), 20))
            grad_l.setColorAt(1.0, QColor(c_acc.red(), c_acc.green(), c_acc.blue(), 0))
            p.setBrush(QBrush(grad_l))
            p.setPen(Qt.PenStyle.NoPen)
            p.drawEllipse(QPointF(1.0, h / 2.0), 12.0, 12.0)
            
            # 2. Sleek crescent curved arc hugging the inner left border
            arc_rect_l = QRectF(1.8, (h - arc_d) / 2.0, arc_d, arc_d)
            
            # Bloom stroke
            pen_bloom = QPen(v_grad_bloom, 2.2)
            pen_bloom.setCapStyle(Qt.PenCapStyle.RoundCap)
            p.setPen(pen_bloom)
            p.drawArc(arc_rect_l, int(130 * 16), int(100 * 16))
            
            # Core stroke
            pen_core = QPen(v_grad_core, 1.1)
            pen_core.setCapStyle(Qt.PenCapStyle.RoundCap)
            p.setPen(pen_core)
            p.drawArc(arc_rect_l, int(145 * 16), int(70 * 16))
            
        if show_right:
            # 1. Subtle radial aura
            grad_r = QRadialGradient(QPointF(w - 1.0, h / 2.0), 12.0)
            grad_r.setColorAt(0.0, QColor(c_peri.red(), c_peri.green(), c_peri.blue(), 45))
            grad_r.setColorAt(0.5, QColor(c_acc.red(), c_acc.green(), c_acc.blue(), 20))
            grad_r.setColorAt(1.0, QColor(c_acc.red(), c_acc.green(), c_acc.blue(), 0))
            p.setBrush(QBrush(grad_r))
            p.setPen(Qt.PenStyle.NoPen)
            p.drawEllipse(QPointF(w - 1.0, h / 2.0), 12.0, 12.0)
            
            # 2. Sleek crescent curved arc hugging the inner right border
            arc_rect_r = QRectF(w - arc_d - 1.8, (h - arc_d) / 2.0, arc_d, arc_d)
            
            # Bloom stroke
            pen_bloom = QPen(v_grad_bloom, 2.2)
            pen_bloom.setCapStyle(Qt.PenCapStyle.RoundCap)
            p.setPen(pen_bloom)
            p.drawArc(arc_rect_r, int(-50 * 16), int(100 * 16))
            
            # Core stroke
            pen_core = QPen(v_grad_core, 1.1)
            pen_core.setCapStyle(Qt.PenCapStyle.RoundCap)
            p.setPen(pen_core)
            p.drawArc(arc_rect_r, int(-35 * 16), int(70 * 16))

        p.end()

    def get_capsule_width(self):
        return self._width

    @staticmethod
    def _smooth_band(x, start_zero, end_one):
        if start_zero == end_one:
            return 1.0 if x >= end_one else 0.0
        t = max(0.0, min(1.0, (x - start_zero) / (end_one - start_zero)))
        return t * t * (3.0 - 2.0 * t)

    def resizeEvent(self, event):
        super().resizeEvent(event)
        if hasattr(self, 'expanded_view'):
            self.expanded_view.move((self.width() - self._expanded_width) // 2, 0)

    def set_capsule_width(self, w):
        self._width = w
        self.setFixedWidth(w)
        offset_x = (self._expanded_width - w) // 2
        self.expanded_view.move(-offset_x, 0)
        if not getattr(self, 'pin_open', False):
            span = max(1, self._expanded_width - self._collapsed_width)
            fraction = max(0.0, min(1.0, (w - self._collapsed_width) / span))
            if self._is_expanded:
                col_alpha = self._smooth_band(fraction, 0.38, 0.0)
                exp_alpha = max(0.02, self._smooth_band(fraction, 0.14, 0.85))
            else:
                exp_alpha = self._smooth_band(fraction, 0.58, 0.98)
                col_alpha = self._smooth_band(fraction, 0.54, 0.05)
            self._collapsed_opacity.setOpacity(col_alpha)
            self.collapsed_view.setVisible(col_alpha > 0.005)
            self.opacity_effect.setOpacity(exp_alpha)
            self.expanded_page.setVisible(self._is_expanded or exp_alpha > 0.005)
            self._transition_glow_alpha = col_alpha
            if self.expanded_page.isVisible() and exp_alpha > 0.005 and w < self._expanded_width:
                pill = QPainterPath()
                pill.addRoundedRect(QRectF(offset_x + 2, 1, max(2, w - 4), self.height() - 2), 18.0, 18.0)
                self.expanded_view.setMask(QRegion(pill.toFillPolygon().toPolygon()))
            else:
                self.expanded_view.clearMask()
        else:
            self.expanded_view.clearMask()
        if hasattr(self, 'on_width_changed') and callable(self.on_width_changed):
            self.on_width_changed(w)

    capsuleWidth = pyqtProperty(int, get_capsule_width, set_capsule_width)

    def set_current_mode(self, idx):
        if getattr(self, "_current_mode", None) == idx and self.mode_buttons[idx].isChecked():
            return
        self.expanded_view.layout().activate()
        target = self.mode_buttons[idx].pos()
        self.selection_slide.stop()
        if self._is_expanded and self.isVisible():
            self.selection_slide.setStartValue(self.selection.pos())
            self.selection_slide.setEndValue(target)
            self.selection_slide.start()
        else:
            self.selection.move(target)
        self._current_mode = idx
        if 0 <= idx < len(self._modes):
            self.lbl_mode_name.setText(self._modes[idx][0])
            
        for i, btn in enumerate(self.mode_buttons):
            btn.blockSignals(True)
            btn.setChecked(i == idx)
            btn.blockSignals(False)
            
        self.update()

    def update_accent(self, accent_hex):
        self.win_accent = accent_hex
        self.update()

    def select_mode(self, idx):
        self.set_current_mode(idx)
        if self.on_mode_changed:
            self.on_mode_changed(idx)

    def mousePressEvent(self, event):
        super().mousePressEvent(event)
        parent = self.parentWidget()
        if hasattr(parent, 'about_modal') and parent.about_modal.isVisible():
            return
        if not self._is_expanded:
            self.expand()

    def enterEvent(self, event):
        super().enterEvent(event)
        parent = self.parentWidget()
        if hasattr(parent, 'about_modal') and parent.about_modal.isVisible():
            return
        self.expand()

    def leaveEvent(self, event):
        super().leaveEvent(event)
        self.collapse()

    def _animate_width(self, expanded):
        if self._anim_group is None:
            self._anim_group = DisplayPositionAnimation(self, b"capsuleWidth", self)
            self._anim_group.finished.connect(self._finish_width)
        self._anim_group.stop()
        self._is_expanded = expanded
        self._collapsed_opacity.setEnabled(True)
        self.opacity_effect.setEnabled(True)
        self.expanded_page.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, not expanded)
        if not expanded:
            for btn in self.mode_buttons:
                btn.setAttribute(Qt.WidgetAttribute.WA_UnderMouse, False)
        self.stack.setCurrentIndex(1 if expanded else 0)
        self.collapsed_view.setVisible(True)
        self.expanded_page.setVisible(True)
        self._anim_group.setDuration(240 if expanded else 260)
        self._anim_group.setEasingCurve(
            QEasingCurve.Type.OutCubic if expanded else QEasingCurve.Type.InOutSine
        )
        self._anim_group.setStartValue(self.width())
        self._anim_group.setEndValue(self._expanded_width if expanded else self._collapsed_width)
        self._anim_group.start()

    def expand(self):
        if not self._is_expanded:
            self._animate_width(True)

    def collapse(self):
        if not getattr(self, 'pin_open', False) and self._is_expanded:
            self._animate_width(False)

    def _finish_width(self):
        self.expanded_view.clearMask()
        self._collapsed_opacity.setEnabled(False)
        self.opacity_effect.setEnabled(False)
        if self._is_expanded:
            self.stack.setCurrentIndex(1)
            self.expanded_page.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, False)
            self.expanded_page.setVisible(True)
            self.collapsed_view.setVisible(False)
            self.opacity_effect.setOpacity(1.0)
            self._transition_glow_alpha = 0.0
        else:
            self.stack.setCurrentIndex(0)
            self.collapsed_view.setVisible(True)
            self._collapsed_opacity.setOpacity(1.0)
            self.expanded_page.setVisible(False)
            self._transition_glow_alpha = 1.0
        self.update()



# ==========================================
# SOUND LIBRARY & CHIME SYNTHESIZER
# ==========================================
CHIME_PRESETS = [
    ("acoustic_bell", "Acoustic Bell (Gentle)"),
    ("windows_chime", "Windows Modern Chime"),
    ("zen_bowl", "Zen Singing Bowl"),
    ("minimal_ping", "Minimal Watch Ping")
]

def synthesize_preset_wav(preset_key, filename, volume=50):
    sample_rate = 44100
    # Audio perceptual volume taper
    gain = max(0.0, min(1.0, (volume / 100.0) ** 1.3))
    
    if preset_key == "windows_chime":
        duration = 1.3
        num_samples = int(sample_rate * duration)
        frames = bytearray()
        for i in range(num_samples):
            t = i / sample_rate
            s1 = 0.0
            if t < 0.45:
                env1 = min(1.0, t / 0.006) * math.exp(-t / 0.16)
                s1 = 0.45 * math.sin(2 * math.pi * 739.99 * t) * env1
            s2 = 0.0
            if t >= 0.08:
                t2 = t - 0.08
                env2 = min(1.0, t2 / 0.006) * math.exp(-t2 / 0.42)
                s2 = (0.55 * math.sin(2 * math.pi * 1108.73 * t2) + 0.15 * math.sin(2 * math.pi * 2217.46 * t2)) * env2
            sample = (s1 + s2) * gain
            sample = max(-0.95, min(0.95, sample))
            frames.extend(struct.pack('<h', int(sample * 32767.0)))
            
    elif preset_key == "zen_bowl":
        duration = 2.0
        num_samples = int(sample_rate * duration)
        frames = bytearray()
        f1, f2, f3 = 329.63, 332.0, 659.25
        for i in range(num_samples):
            t = i / sample_rate
            env = min(1.0, t / 0.015) * math.exp(-t / 0.75)
            sample = (0.45 * math.sin(2 * math.pi * f1 * t) + 0.35 * math.sin(2 * math.pi * f2 * t) + 0.20 * math.sin(2 * math.pi * f3 * t)) * env * gain
            sample = max(-0.95, min(0.95, sample))
            frames.extend(struct.pack('<h', int(sample * 32767.0)))
            
    elif preset_key == "minimal_ping":
        duration = 0.9
        num_samples = int(sample_rate * duration)
        frames = bytearray()
        for i in range(num_samples):
            t = i / sample_rate
            s1 = 0.0
            if t < 0.22:
                env1 = min(1.0, t / 0.004) * math.exp(-t / 0.07)
                s1 = 0.5 * math.sin(2 * math.pi * 880.0 * t) * env1
            s2 = 0.0
            if t >= 0.09:
                t2 = t - 0.09
                env2 = min(1.0, t2 / 0.004) * math.exp(-t2 / 0.12)
                s2 = 0.5 * math.sin(2 * math.pi * 1174.66 * t2) * env2
            sample = (s1 + s2) * gain
            sample = max(-0.95, min(0.95, sample))
            frames.extend(struct.pack('<h', int(sample * 32767.0)))
            
    else: # "acoustic_bell" default
        duration = 1.8
        num_samples = int(sample_rate * duration)
        frames = bytearray()
        f1, f2, f3 = 587.33, 880.00, 1174.66
        for i in range(num_samples):
            t = i / sample_rate
            attack = min(1.0, t / 0.008)
            decay = math.exp(-t / 0.55)
            env = attack * decay
            sample = (
                0.55 * math.sin(2.0 * math.pi * f1 * t) +
                0.30 * math.sin(2.0 * math.pi * f2 * t) +
                0.15 * math.sin(2.0 * math.pi * f3 * t)
            ) * env * gain
            sample = max(-0.95, min(0.95, sample))
            frames.extend(struct.pack('<h', int(sample * 32767.0)))

    os.makedirs(os.path.dirname(os.path.abspath(filename)), exist_ok=True)
    with wave.open(filename, 'wb') as wav_file:
        wav_file.setnchannels(1)
        wav_file.setsampwidth(2)
        wav_file.setframerate(sample_rate)
        wav_file.writeframes(frames)

def scale_custom_wav(src_path, dst_path, volume=50):
    gain = max(0.0, min(1.0, (volume / 100.0) ** 1.3))
    try:
        with wave.open(src_path, 'rb') as src:
            nchannels = src.getnchannels()
            sampwidth = src.getsampwidth()
            framerate = src.getframerate()
            nframes = src.getnframes()
            raw = src.readframes(nframes)
        if sampwidth in (1, 2, 3, 4):
            if sampwidth == 1:
                scaled = bytes(max(0, min(255, int(128 + (b - 128) * gain))) for b in raw)
            elif sampwidth == 2:
                count = len(raw) // 2
                samples = struct.unpack(f'<{count}h', raw[:count * 2])
                scaled = struct.pack(f'<{count}h', *(max(-32767, min(32767, int(s * gain))) for s in samples))
            elif sampwidth == 3:
                scaled_buf = bytearray(len(raw) - (len(raw) % 3))
                for off in range(0, len(scaled_buf), 3):
                    val = int.from_bytes(raw[off:off + 3], 'little', signed=True)
                    val = max(-8388607, min(8388607, int(val * gain)))
                    scaled_buf[off:off + 3] = val.to_bytes(3, 'little', signed=True)
                scaled = bytes(scaled_buf)
            else:
                count = len(raw) // 4
                samples = struct.unpack(f'<{count}i', raw[:count * 4])
                scaled = struct.pack(f'<{count}i', *(max(-2147483647, min(2147483647, int(s * gain))) for s in samples))
            os.makedirs(os.path.dirname(os.path.abspath(dst_path)), exist_ok=True)
            with wave.open(dst_path, 'wb') as dst:
                dst.setnchannels(nchannels)
                dst.setsampwidth(sampwidth)
                dst.setframerate(framerate)
                dst.writeframes(scaled)
            return dst_path
    except Exception as e:
        print("Could not scale custom wav:", e)
    return src_path

def get_chime_sound_path(preset="acoustic_bell", volume=50, custom_path=""):
    cache_dir = None
    for candidate in (
        os.path.join(os.path.expanduser("~"), ".dinoscreener"),
        os.path.join(tempfile.gettempdir(), "dinoscreener"),
    ):
        try:
            os.makedirs(candidate, exist_ok=True)
            probe = os.path.join(candidate, ".write_test")
            with open(probe, "wb"):
                pass
            os.unlink(probe)
            cache_dir = candidate
            break
        except OSError:
            continue

    if custom_path and os.path.exists(custom_path):
        if custom_path.lower().endswith(".wav") and cache_dir:
            try:
                import hashlib
                st = os.stat(custom_path)
                sig = f"{os.path.abspath(custom_path)}|{st.st_mtime_ns}|{st.st_size}".encode("utf-8")
                tag = hashlib.sha256(sig).hexdigest()[:10]
            except OSError:
                tag = "custom"
            scaled_dst = os.path.join(cache_dir, f"custom_{tag}_vol{volume}.wav")
            if os.path.exists(scaled_dst) and os.path.getsize(scaled_dst) > 44:
                return scaled_dst
            return scale_custom_wav(custom_path, scaled_dst, volume)
        return custom_path

    if not cache_dir:
        return ""
    target_filename = os.path.join(cache_dir, f"chime_{preset}_vol{volume}.wav")
    if not os.path.exists(target_filename) or os.path.getsize(target_filename) < 500:
        synthesize_preset_wav(preset, target_filename, volume)
    return target_filename

def play_chime(preset="acoustic_bell", volume=50, custom_path=""):
    sound_path = get_chime_sound_path(preset=preset, volume=volume, custom_path=custom_path)
    if not sound_path or not os.path.exists(sound_path):
        return
    if sys.platform == "win32":
        if sound_path.lower().endswith(".wav"):
            try:
                import winsound
                winsound.PlaySound(sound_path, winsound.SND_ASYNC | winsound.SND_FILENAME)
                return
            except Exception:
                pass
        else:
            try:
                winmm = ctypes.windll.winmm
                winmm.mciSendStringW("close dinoscreener_chime", None, 0, None)
                safe_path = sound_path.replace('"', "")
                if winmm.mciSendStringW(f'open "{safe_path}" alias dinoscreener_chime', None, 0, None) == 0:
                    mci_vol = int(max(0, min(1000, volume * 10)))
                    winmm.mciSendStringW(f"setaudio dinoscreener_chime volume to {mci_vol}", None, 0, None)
                    if winmm.mciSendStringW("play dinoscreener_chime", None, 0, None) == 0:
                        return
                    winmm.mciSendStringW("close dinoscreener_chime", None, 0, None)
            except Exception:
                pass
    # Linux fallback
    def _play_linux():
        is_wav = sound_path.lower().endswith(".wav")
        players = (
            ["paplay", "pw-play", "aplay", "ffplay -nodisp -autoexit", "mpv --no-video --really-quiet"]
            if is_wav else
            ["paplay", "pw-play", "ffplay -nodisp -autoexit", "mpv --no-video --really-quiet", "mpg123 -q"]
        )
        for player in players:
            cmd = player.split() + [sound_path]
            if not shutil.which(cmd[0]):
                continue
            try:
                subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                return
            except OSError:
                continue
    threading.Thread(target=_play_linux, daemon=True).start()


# ==========================================
# IN-APP UPDATE CHECKER & DOWNLOAD WORKERS
# ==========================================
def parse_version_tuple(v_str):
    base = str(v_str).split('-', 1)[0]
    nums = re.findall(r'\d+', base)
    return tuple(int(n) for n in nums) if nums else (0,)

def is_newer_version(latest, current):
    return parse_version_tuple(latest) > parse_version_tuple(current)

class UpdateCheckerWorker(QThread):
    update_result = pyqtSignal(bool, str, str, str) # has_update, latest_tag, body, download_url
    check_failed = pyqtSignal(str)
    
    _lock = threading.Lock()
    _next_check = 0.0
    _result = None
    _error = ""

    def run(self):
        cls = type(self)
        with cls._lock:
            if time.monotonic() >= cls._next_check:
                delay = 120
                cls._result, cls._error = None, ""
                try:
                    cls._result = self.fetch_release()
                except urllib.error.HTTPError as error:
                    cls._error = str(error)
                    if error.code in (403, 429):
                        retry = error.headers.get("Retry-After", "")
                        reset = error.headers.get("X-RateLimit-Reset", "")
                        delay = max(delay, int(retry) if retry.isdecimal() else 0,
                                    int(reset) - time.time() if reset.isdecimal() else 0)
                        cls._error = "GitHub is limiting requests. Please try again later."
                except Exception as error:
                    cls._error = str(error)
                cls._next_check = time.monotonic() + delay
            result, error = cls._result, cls._error
        if result is None:
            self.check_failed.emit(error)
        else:
            self.update_result.emit(*result)

    @staticmethod
    def fetch_release(etag="", meta=None):
        headers = {"User-Agent": "Dinoscreener-Screensaver"}
        if etag:
            headers["If-None-Match"] = etag
        req = urllib.request.Request(
            f"https://api.github.com/repos/{APP_GITHUB_REPO}/releases/latest",
            headers=headers
        )
        try:
            with urllib.request.urlopen(req, timeout=6) as resp:
                if isinstance(meta, dict):
                    meta["etag"] = resp.headers.get("ETag", "") or etag
                    meta["not_modified"] = False
                data = json.loads(resp.read().decode('utf-8'))
        except urllib.error.HTTPError as err:
            if err.code == 304:
                if isinstance(meta, dict):
                    meta["etag"] = err.headers.get("ETag", "") or etag
                    meta["not_modified"] = True
                return False, "", "", ""
            raise

        latest_tag = data.get("tag_name", "")
        if data.get("draft") or data.get("prerelease") or "android" in latest_tag.lower():
            return False, "", "", ""
        body = data.get("body", "")
        assets = data.get("assets", [])

        download_url = ""
        if sys.platform == "win32":
            for asset in assets:
                name = asset.get("name", "").lower()
                if name.endswith("windows.zip") or name.endswith(".zip"):
                    download_url = asset.get("browser_download_url")
                    break
            if not download_url:
                for asset in assets:
                    name = asset.get("name", "").lower()
                    if name.endswith(".scr") or name.endswith(".exe"):
                        download_url = asset.get("browser_download_url")
                        break
        else:
            for asset in assets:
                name = asset.get("name", "").lower()
                if "linux" in name and (name.endswith((".tar.gz", ".tgz", ".zip")) or "." not in name):
                    download_url = asset.get("browser_download_url")
                    break

        has_update = is_newer_version(latest_tag, APP_VERSION)
        return has_update, latest_tag, body, download_url

class DownloadWorker(QThread):
    progress = pyqtSignal(int, int) # downloaded, total
    finished = pyqtSignal(str) # downloaded file path
    failed = pyqtSignal(str)
    
    def __init__(self, url, parent=None):
        super().__init__(parent)
        self.url = url
        
    def run(self):
        try:
            import urllib.parse
            parsed = urllib.parse.urlparse(self.url)
            host = (parsed.hostname or "").lower()
            if parsed.scheme != "https" or not (
                host == "github.com" or host.endswith(".github.com") or host.endswith(".githubusercontent.com")
            ):
                raise ValueError(f"Blocked untrusted download URL: {self.url}")
            temp_dir = os.path.join(tempfile.gettempdir(), "dinoscreener_update")
            os.makedirs(temp_dir, exist_ok=True)
            filename = self.url.split("/")[-1].split("?")[0]
            if not filename:
                filename = "dinoscreener_update.bin"
            target_path = os.path.join(temp_dir, filename)
            
            req = urllib.request.Request(self.url, headers={"User-Agent": "Dinoscreener-Screensaver"})
            with urllib.request.urlopen(req, timeout=45) as resp:
                total_size = int(resp.headers.get("Content-Length", 0))
                downloaded = 0
                chunk_size = 65536
                with open(target_path, "wb") as f:
                    while True:
                        chunk = resp.read(chunk_size)
                        if not chunk:
                            break
                        f.write(chunk)
                        downloaded += len(chunk)
                        self.progress.emit(downloaded, total_size)
            self.finished.emit(target_path)
        except Exception as e:
            self.failed.emit(str(e))


# ==========================================
# MATERIAL YOU EXPRESSIVE LOADER & ABOUT DIALOG
# ==========================================
class MaterialYouLoader(QWidget):
    """Google Material Design 3 Expressive indeterminate linear loader with fluid sinusoidal dual pulse."""
    def __init__(self, accent_hex="#0078D4", parent=None):
        super().__init__(parent)
        self.accent_hex = accent_hex
        self.setFixedHeight(5)
        self._anim_pos = 0.0
        self._timer = QTimer(self)
        self._timer.setInterval(16)  # ~60 fps smooth frame pacing
        self._timer.timeout.connect(self._on_tick)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setVisible(False)

    def set_accent_color(self, hex_code):
        self.accent_hex = hex_code
        self.update()

    def start(self):
        self._anim_pos = 0.0
        self.setVisible(True)
        if not self._timer.isActive():
            self._timer.start()
        self.update()

    def stop(self):
        self._timer.stop()
        self.setVisible(False)

    def _on_tick(self):
        self._anim_pos = (self._anim_pos + 0.018) % 1.0
        self.update()

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        w, h = float(self.width()), float(self.height())
        r = h / 2.0
        
        # Subtle translucent track
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(255, 255, 255, 20))
        p.drawRoundedRect(QRectF(0, 0, w, h), r, r)
        
        # Primary expressive pulse
        t = self._anim_pos
        accent_q = QColor(self.accent_hex)
        s1_head = min(1.0, t * 1.5)
        s1_tail = max(0.0, (t - 0.35) * 1.5)
        x1 = s1_tail * w
        x2 = s1_head * w
        bar1_w = max(16.0, x2 - x1)
        p.setBrush(accent_q)
        p.drawRoundedRect(QRectF(x1, 0, bar1_w, h), r, r)
        
        # Secondary trailing pulse (Material You expressive rhythm)
        if t > 0.35:
            t2 = (t - 0.35) / 0.65
            s2_head = min(1.0, t2 * 1.4)
            s2_tail = max(0.0, (t2 - 0.35) * 1.4)
            x2_1 = s2_tail * w
            x2_2 = s2_head * w
            bar2_w = max(9.0, x2_2 - x2_1)
            accent_soft = QColor(accent_q.red(), accent_q.green(), accent_q.blue(), 180)
            p.setBrush(accent_soft)
            p.drawRoundedRect(QRectF(x2_1, 0, bar2_w, h), r, r)
            
        p.end()


class PaletteStrip(QWidget):
    colors = ('#F1DAD4','#EFC9CB','#DCB1EE','#F1B5D8','#E89EAE','#F48BAB',
              '#F8BDA2','#F0CA99','#A1E4AD','#A8E1D9','#89BDD8','#7CD7DE',
              '#C6C6F0','#9B8C9F','#D5DCE8')

    def __init__(self):
        super().__init__()
        self.setFixedHeight(22)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)

        self.gradient = QLinearGradient(0, 0, 1, 0)
        self.gradient.setSpread(QLinearGradient.Spread.RepeatSpread)
        for index, color in enumerate(self.colors):
            start = index / len(self.colors)
            end = (index + 1) / len(self.colors)
            self.gradient.setColorAt(start, QColor(color))
            self.gradient.setColorAt(end - 0.0015, QColor(color))
        self.gradient.setColorAt(1, QColor(self.colors[0]))
        self.travel = QVariantAnimation(self)
        self.travel.setDuration(60000)
        self.travel.setStartValue(0.0)
        self.travel.setEndValue(1.0)
        self.travel.setLoopCount(-1)
        self.travel.valueChanged.connect(lambda _: self.update())

    def showEvent(self, event):
        super().showEvent(event)
        self.travel.start()

    def hideEvent(self, event):
        self.travel.stop()
        super().hideEvent(event)

    def paintEvent(self, event):
        bar = QRectF(self.rect()).adjusted(8, 8, -8, -8)
        if bar.isEmpty():
            return
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        path = QPainterPath()
        path.addRoundedRect(bar, bar.height()/2, bar.height()/2)
        painter.setClipPath(path)
        phase = self.travel.currentValue()
        painter.translate(bar.left() - phase * bar.width(), bar.top())
        painter.scale(bar.width(), 1)
        painter.fillRect(QRectF(phase, 0, 1, bar.height()), self.gradient)
        painter.end()


class ResetDismissFilter(QObject):
    def eventFilter(self, watched, event):
        settings = self.parent()
        if event.type() == QEvent.Type.MouseButtonPress:
            field = QApplication.focusWidget()
            if isinstance(field, PercentageField) and not field.rect().contains(field.mapFromGlobal(event.globalPosition().toPoint())):
                field.clearFocus()
        if event.type() == QEvent.Type.MouseButtonPress and settings.reset_state == 1:
            buttons = [settings.reset_button]
            studio = getattr(settings,'studio',None)
            if studio:
                buttons.append(studio.action_dock.btn_reset)
            point = event.globalPosition().toPoint()
            if not any(b.isVisible() and b.rect().contains(b.mapFromGlobal(point)) for b in buttons):
                settings.set_reset_state(0)
        return False


def about_mode_badges():
    row = QHBoxLayout()
    row.setAlignment(Qt.AlignmentFlag.AlignCenter)
    row.setSpacing(8)
    for title, asset, tint in (
        ("Dino Clock", "dino", "149, 216, 180"),
        ("Flip Clock", "flip", "169, 190, 235"),
        ("Rotary Clock", "rotary", "238, 189, 148"),
        ("Ambient Mode", "ambient", "167, 162, 246"),
    ):
        badge = QFrame()
        badge.setObjectName("modeBadge")
        badge.setStyleSheet(f"QFrame#modeBadge {{background: rgba({tint}, 0.055); "
                            f"border: 1px solid rgba({tint}, 0.19); border-radius: 8px;}}")
        content = QHBoxLayout(badge)
        content.setContentsMargins(7, 3, 7, 3)
        content.setSpacing(6)
        icon = QLabel()
        icon.setFixedSize(19, 19)
        artwork = QIcon(str(Path(__file__).parent / "ui-assets" / f"badge-{asset}.svg"))
        icon.setPixmap(artwork.pixmap(icon.size(), icon.devicePixelRatioF()))
        icon.setAlignment(Qt.AlignmentFlag.AlignCenter)
        label = QLabel(title)
        label.setObjectName("modeBadgeLabel")
        label.setStyleSheet("background: transparent; color: #DFE2E5; font: 600 11px 'Google Sans Flex';")
        content.addWidget(icon)
        content.addWidget(label)
        row.addWidget(badge)
    return row


class ConfettiOverlay(QWidget):
    def __init__(self, button):
        flags = (Qt.WindowType.Tool | Qt.WindowType.FramelessWindowHint |
                 Qt.WindowType.WindowStaysOnTopHint | Qt.WindowType.WindowTransparentForInput |
                 Qt.WindowType.WindowDoesNotAcceptFocus)
        self.in_studio = button.window().objectName() == "fullscreenStudioRoot"
        super().__init__(button.window(), Qt.WindowType.Widget if self.in_studio else flags)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating)
        self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose)
        self.bursts = []
        self.dino = QIcon(str(Path(__file__).parent / "ui-assets" / "badge-dino.svg")).pixmap(32, 32)
        self.spark = QPainterPath()
        self.spark.moveTo(0, -1)
        for x, y in ((.25,-.25),(1,0),(.25,.25),(0,1),(-.25,.25),(-1,0),(-.25,-.25)):
            self.spark.lineTo(x, y)
        self.spark.closeSubpath()
        self.timer = QTimer(self)
        self.timer.setTimerType(Qt.TimerType.PreciseTimer)
        self.timer.timeout.connect(self.advance)

    def burst(self, button, number):
        if self.in_studio:
            self.setGeometry(self.parentWidget().rect())
            self.raise_()
        else:
            self.setGeometry(button.screen().geometry())
        origin = QPointF(self.mapFromGlobal(button.mapToGlobal(button.rect().center())))
        rng = random.Random()
        palette = PaletteStrip.colors
        colors = rng.sample(palette, 5)
        pieces = []
        for index in range(54):
            shape = rng.choice(("ribbon", "dot", "spark"))
            if number % 5 == 0 and index < 6:
                shape = "dino"
            pieces.append((rng.uniform(0, self.width()), rng.uniform(.05, .92)*self.height(),
                           rng.uniform(0, .12), rng.uniform(-5, 5), rng.uniform(3, 6),
                           QColor(rng.choice(colors)), shape))
        self.bursts = self.bursts[-5:]
        self.bursts.append((time.monotonic(), origin, pieces))
        if not self.timer.isActive():
            self.timer.start(16)
        self.show()
        self.update()

    def advance(self):
        now = time.monotonic()
        self.bursts = [burst for burst in self.bursts if now - burst[0] < 2.2]
        if self.bursts:
            self.update()
        else:
            self.timer.stop()
            self.hide()

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setPen(Qt.PenStyle.NoPen)
        now = time.monotonic()
        for started, origin, pieces in self.bursts:
            age = (now - started) / 2.2
            for target_x, target_y, delay, spin, size, color, shape in pieces:
                t = (age - delay) / (1 - delay)
                if not 0 < t < 1:
                    continue
                spread = 1 - (1-t)**3
                x = origin.x() + (target_x-origin.x())*spread + 12*t*math.sin(9*t+spin)
                y = origin.y() + (target_y-origin.y())*spread + self.height()*(.7*t*t-.55*t)
                p.save()
                p.translate(x, y)
                p.rotate(spin * (12 + 36*t))
                p.setBrush(color)
                p.setOpacity(min(1, (1-t)*4))
                if shape == "dino":
                    p.drawPixmap(QRectF(-8,-8,16,16), self.dino, QRectF(self.dino.rect()))
                elif shape == "spark":
                    p.scale(size, size)
                    p.drawPath(self.spark)
                elif shape == "dot":
                    p.drawEllipse(QPointF(), size*.65, size*.65)
                else:
                    p.drawRoundedRect(QRectF(-size/2, -size, size, 2*size), 1, 1)
                p.restore()


class AboutLogoButton(NativePushButton):
    def __init__(self):
        super().__init__()
        self.setAccessibleName("Celebrate with Dinoscreener")
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setAutoDefault(False)
        self.confetti = None
        self.tap_count = 0
        self.clicked.connect(self.celebrate)

    def celebrate(self):
        if self.confetti is None:
            self.confetti = ConfettiOverlay(self)
        self.tap_count += 1
        self.confetti.burst(self, self.tap_count)

    def hideEvent(self, event):
        if self.confetti is not None:
            self.confetti.timer.stop()
            self.confetti.bursts.clear()
            self.confetti.close()
            self.confetti = None
        super().hideEvent(event)


class ContentHeightAbout:
    _manual_checks = []
    _cooldown_until = 0.0

    def check_updates_clicked(self, checked=False, *, automatic=False):
        now = time.monotonic()
        if getattr(self, "_checking", False):
            return
        if now < ContentHeightAbout._cooldown_until:
            self.finish_update_check()
            return
        if not automatic:
            recent = ContentHeightAbout._manual_checks
            recent[:] = [started for started in recent if now - started < 30]
            recent.append(now)
            if len(recent) >= 3:
                ContentHeightAbout._cooldown_until = now + 30
                recent.clear()
        self._checking = True
        self._show_result_after = now + 3.5
        self.lbl_status.setText("Checking for updates…")
        self.btn_check.setEnabled(False)
        self.btn_install.setEnabled(False)
        self.material_loader.start()
        worker = UpdateCheckerWorker(QApplication.instance())
        worker.update_result.connect(self.queue_update_result)
        worker.check_failed.connect(self.queue_update_error)
        worker.finished.connect(worker.deleteLater)
        worker.start()

    def queue_update_result(self, *result):
        self.schedule_update_result(self.on_update_result, result)

    def queue_update_error(self, error):
        self.schedule_update_result(self.on_check_failed, (error,))

    def schedule_update_result(self, callback, args):
        self._pending_result = callback, args
        delay = max(0, math.ceil((self._show_result_after - time.monotonic()) * 1000))
        QTimer.singleShot(delay, Qt.TimerType.PreciseTimer, self.deliver_update_result)

    def deliver_update_result(self):
        callback, args = self._pending_result
        del self._pending_result
        self._checking = False
        self.btn_install.setEnabled(True)
        callback(*args)

    def finish_update_check(self):
        if getattr(self, "_checking", False) or not self.progress_bar.isHidden():
            return
        seconds = math.ceil(ContentHeightAbout._cooldown_until - time.monotonic())
        self.btn_check.setEnabled(seconds <= 0)
        self.btn_check.setText(f"Check again in {seconds}s" if seconds > 0 else "Check for Updates")
        if seconds > 0:
            if not hasattr(self, "_cooldown_timer"):
                self._cooldown_timer = QTimer(self.btn_check)
                self._cooldown_timer.setSingleShot(True)
                self._cooldown_timer.timeout.connect(self.finish_update_check)
            self._cooldown_timer.start(1000)

    def install_update_clicked(self):
        if not self.latest_download_url:
            QDesktopServices.openUrl(QUrl(f"{APP_GITHUB_URL}/releases/latest"))
            return
        self.btn_install.setEnabled(False)
        self.btn_check.setEnabled(False)
        self.material_loader.stop()
        self.progress_bar.setVisible(True)
        self.progress_bar.setValue(0)
        self.lbl_status.setText(f"Downloading {self.latest_tag} from GitHub...")

        self.down_worker = DownloadWorker(self.latest_download_url, QApplication.instance())
        self.down_worker.progress.connect(self.on_download_progress)
        self.down_worker.finished.connect(self.on_download_finished)
        self.down_worker.failed.connect(self.on_download_failed)
        self.down_worker.finished.connect(self.down_worker.deleteLater)
        self.down_worker.start()

    def on_download_progress(self, downloaded, total):
        if total > 0:
            pct = int((downloaded / total) * 100)
            self.progress_bar.setValue(pct)
            mb_down = downloaded / (1024 * 1024)
            mb_tot = total / (1024 * 1024)
            self.lbl_status.setText(f"Downloading {self.latest_tag}: {mb_down:.1f} MB / {mb_tot:.1f} MB ({pct}%)")
        else:
            mb_down = downloaded / (1024 * 1024)
            self.lbl_status.setText(f"Downloading {self.latest_tag}: {mb_down:.1f} MB...")

    def on_download_finished(self, downloaded_file):
        self.progress_bar.setValue(100)
        self.lbl_status.setText("Download complete! Applying update...")
        self.apply_update(downloaded_file)

    def on_download_failed(self, err_msg):
        self.btn_install.setEnabled(True)
        self.progress_bar.setVisible(False)
        self.finish_update_check()
        self.lbl_status.setText(f"Download failed: {err_msg}. Opening GitHub release...")
        QDesktopServices.openUrl(QUrl(f"{APP_GITHUB_URL}/releases/latest"))

    def apply_update(self, downloaded_file):
        target_dir = os.path.dirname(os.path.abspath(downloaded_file))
        new_bin_path = downloaded_file
        lower_dl = downloaded_file.lower()
        is_archive = lower_dl.endswith((".zip", ".tar.gz", ".tgz"))
        if is_archive:
            extract_dir = os.path.join(target_dir, "extracted")
            try:
                shutil.rmtree(extract_dir, ignore_errors=True)
                os.makedirs(extract_dir, exist_ok=True)
                extract_root = os.path.abspath(extract_dir)
                if lower_dl.endswith(".zip"):
                    with zipfile.ZipFile(downloaded_file, 'r') as zip_ref:
                        for member in zip_ref.infolist():
                            dest = os.path.abspath(os.path.join(extract_root, member.filename))
                            if os.path.commonpath([extract_root, dest]) != extract_root:
                                raise ValueError(f"Unsafe archive entry: {member.filename}")
                            zip_ref.extract(member, extract_root)
                else:
                    import tarfile
                    with tarfile.open(downloaded_file, 'r:gz') as tar_ref:
                        for member in tar_ref.getmembers():
                            dest = os.path.abspath(os.path.join(extract_root, member.name))
                            if os.path.commonpath([extract_root, dest]) != extract_root:
                                raise ValueError(f"Unsafe archive entry: {member.name}")
                            if member.issym() or member.islnk():
                                raise ValueError(f"Unsafe link entry: {member.name}")
                        tar_ref.extractall(extract_root, filter="data")

                new_bin_path = None
                if sys.platform == "win32":
                    prefer_scr = sys.executable.lower().endswith(".scr")
                    candidates = []
                    for root_dir, _, files in os.walk(extract_root):
                        for f in sorted(files):
                            if f.lower().endswith((".exe", ".scr")):
                                candidates.append(os.path.join(root_dir, f))
                    if candidates:
                        ext = ".scr" if prefer_scr else ".exe"
                        new_bin_path = next((p for p in candidates if p.lower().endswith(ext)), candidates[0])
                else:
                    linux_names = ("dinoscreener", "dinoscreener-linux-x86_64")
                    for root_dir, _, files in os.walk(extract_root):
                        for f in sorted(files):
                            if f.lower() in linux_names:
                                new_bin_path = os.path.join(root_dir, f)
                                break
                        if new_bin_path:
                            break
                if not new_bin_path:
                    raise FileNotFoundError("No executable found inside update archive.")
            except Exception as e:
                self.progress_bar.setVisible(False)
                self.btn_install.setEnabled(True)
                self.finish_update_check()
                self.lbl_status.setText(f"Update failed: {html.escape(str(e))}")
                return

        if not getattr(sys, 'frozen', False):
            self.progress_bar.setVisible(False)
            self.btn_install.setEnabled(True)
            self.finish_update_check()
            self.lbl_status.setText(
                f"Update downloaded to:<br><code>{new_bin_path}</code><br>"
                f"Since you are running from Python source, run <code>git pull</code> or execute the binary above."
            )
            return

        current_exe = sys.executable
        if sys.platform == "win32":
            bat_path = os.path.join(tempfile.gettempdir(), "dinoscreener_apply.bat")
            safe_src = new_bin_path.replace("%", "%%")
            safe_dst = current_exe.replace("%", "%%")
            with open(bat_path, "w", encoding="utf-8") as bat:
                bat.write(f"""@echo off
set /a tries=0
timeout /t 1 /nobreak >nul
:retry
set /a tries+=1
copy /y "{safe_src}" "{safe_dst}" >nul 2>&1
if errorlevel 1 (
    if %tries% GEQ 20 (
        powershell -NoProfile -Command "Start-Process cmd -Verb RunAs -Wait -ArgumentList '/c copy /y ""{safe_src}"" ""{safe_dst}""'" >nul 2>&1
        if errorlevel 1 (
            explorer.exe /select,"{safe_src}"
            del "%~f0"
            exit /b 1
        )
        goto launched
    )
    timeout /t 1 /nobreak >nul
    goto retry
)
:launched
start "" "{safe_dst}" /c
del "%~f0"
""")
            subprocess.Popen(["cmd.exe", "/c", bat_path], creationflags=0x08000000)
            QApplication.quit()
        else:
            sh_path = os.path.join(tempfile.gettempdir(), "dinoscreener_apply.sh")
            with open(sh_path, "w", encoding="utf-8") as sh:
                sh.write(f"""#!/bin/sh
sleep 1
chmod +x "{new_bin_path}"
cp -f "{new_bin_path}" "{current_exe}"
"{current_exe}" --settings &
rm -- "$0"
""")
            os.chmod(sh_path, 0o755)
            subprocess.Popen(["/bin/sh", sh_path])
            QApplication.quit()

    def build_updates_card(self, btn_spacing=10, parent_card_pad=(16, 12, 16, 12)):
        card_upd = QFrame()
        card_upd.setObjectName("aboutCard")
        card_upd.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Maximum)
        upd_layout = QVBoxLayout(card_upd)
        upd_layout.setContentsMargins(*parent_card_pad)
        upd_layout.setSpacing(7)

        lbl_upd_head = QLabel("UPDATES")
        lbl_upd_head.setStyleSheet("background: transparent; font-size: 10px; font-weight: 700; color: #858585; letter-spacing: 0.6px;")
        upd_layout.addWidget(lbl_upd_head)

        self.lbl_status = QLabel(f"✓ You're on the newest release (<b>{APP_VERSION}</b>).")
        self.lbl_status.setTextFormat(Qt.TextFormat.RichText)
        self.lbl_status.setWordWrap(True)
        self.lbl_status.setStyleSheet("background: transparent; font-size: 11.5px; color: #E6E6E6;")
        upd_layout.addWidget(self.lbl_status)

        self.release_notes_box = QFrame()
        self.release_notes_box.setObjectName("storyInnerBox")
        notes_layout = QVBoxLayout(self.release_notes_box)
        notes_layout.setContentsMargins(12, 8, 12, 9)
        notes_layout.setSpacing(0)
        self.lbl_release_notes = QLabel("")
        self.lbl_release_notes.setObjectName("releaseNotesLabel")
        self.lbl_release_notes.setTextFormat(Qt.TextFormat.RichText)
        self.lbl_release_notes.setWordWrap(True)
        self.lbl_release_notes.setStyleSheet("background: transparent; color: #C8D3DF; font-size: 11px;")
        notes_layout.addWidget(self.lbl_release_notes)
        self.release_notes_box.setVisible(False)
        upd_layout.addWidget(self.release_notes_box)

        self.material_loader = MaterialYouLoader(MATERIAL["primary"], self)
        upd_layout.addWidget(self.material_loader)

        self.progress_bar = QProgressBar()
        self.progress_bar.setVisible(False)
        upd_layout.addWidget(self.progress_bar)

        upd_btn_row = QHBoxLayout()
        upd_btn_row.setSpacing(btn_spacing)

        self.btn_check = QPushButton("Check for Updates")
        self.btn_check.setObjectName("glassBtn")
        self.btn_check.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_check.clicked.connect(self.check_updates_clicked)
        upd_btn_row.addWidget(self.btn_check, stretch=1)

        self.btn_install = QPushButton("Download & Install")
        self.btn_install.setObjectName("accentBtn")
        self.btn_install.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_install.setVisible(False)
        self.btn_install.clicked.connect(self.install_update_clicked)
        upd_btn_row.addWidget(self.btn_install, stretch=1)

        upd_layout.addLayout(upd_btn_row)
        return card_upd

    def on_update_result(self, has_update, latest_tag, body, download_url):
        self.material_loader.stop()
        self.finish_update_check()
        self.latest_download_url = download_url
        self.latest_tag = latest_tag
        if has_update:
            self.lbl_status.setText(f"<b>Update {html.escape(latest_tag)} available</b> · Current version is {APP_VERSION}.")
            notes_html = format_release_notes(body)
            self.lbl_release_notes.setText(notes_html)
            self.release_notes_box.setVisible(bool(notes_html))
            self.btn_install.setVisible(True)
            self.btn_install.setText(f"Download & Install {latest_tag}")
        else:
            self.lbl_status.setText(f"✓ You are running the newest release (<b>{APP_VERSION}</b>).")
            self.lbl_release_notes.setText("")
            self.release_notes_box.setVisible(False)
            self.btn_install.setVisible(False)
        self._fit_height()
        if getattr(self, "studio", None) and self.isVisible():
            cache_frosted_backdrop(self, self.studio, self.pos())

    def on_check_failed(self, err_msg):
        self.material_loader.stop()
        self.finish_update_check()
        self.release_notes_box.setVisible(False)
        self.lbl_status.setText(f"Could not connect to GitHub API: {err_msg}")
        self._fit_height()

    def _fit_height(self):
        if not self.layout():
            return
        if not hasattr(self, "_about_scroll"):
            self.setMinimumHeight(0)
            self.setMaximumHeight(16777215)
            layout = self.layout()
            layout.activate()
            height = layout.totalHeightForWidth(self.width())
            target_h = height if height > 0 else layout.sizeHint().height()
            self._about_content_height = target_h
        else:
            content = self._about_scroll.widget()
            c_layout = content.layout()
            c_layout.activate()
            w = max(content.width(), self.width() - 14)
            height = c_layout.totalHeightForWidth(w)
            target_h = height if height > 0 else c_layout.sizeHint().height()
            content.setMinimumSize(w, target_h)
            self._about_content_height = target_h
        limit = (self.studio.height() - 24) if getattr(self, "studio", None) else (
            (self.screen().availableGeometry().height() - 40) if self.screen() else target_h
        )
        if limit > 120 and target_h > limit and not hasattr(self, "_about_scroll"):
            content = QWidget()
            content.setObjectName("aboutScrollContent")
            content.setStyleSheet("QWidget#aboutScrollContent { background: transparent; }")
            content.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
            content.setLayout(self.layout())
            content.setMinimumSize(self.width(), target_h)
            self._about_scroll = QScrollArea(self)
            self._about_scroll.setWidgetResizable(True)
            self._about_scroll.setFrameShape(QFrame.Shape.NoFrame)
            self._about_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
            self._about_scroll.viewport().setAutoFillBackground(False)
            self._about_scroll.viewport().setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
            self._about_scroll.setWidget(content)
            outer = QVBoxLayout(self)
            outer.setContentsMargins(0, 0, 0, 0)
            outer.addWidget(self._about_scroll)
            self.setFixedWidth(self.width() + 14)
            self.setFixedHeight(limit)
        elif hasattr(self, "_about_scroll"):
            self.setFixedHeight(min(limit, target_h) if limit > 120 else target_h)
        else:
            self.setFixedHeight(target_h)
        if getattr(self, "studio", None):
            self.move((self.studio.width() - self.width()) // 2,
                      max(12, (self.studio.height() - self.height()) // 2))

    def event(self, event):
        handled = super().event(event)
        if event.type() == QEvent.Type.Show and hasattr(self, "btn_check"):
            self.finish_update_check()
        if event.type() in (QEvent.Type.Show, QEvent.Type.LayoutRequest):
            self._fit_height()
        return handled


class AboutDialog(ContentHeightAbout, QDialog):
    def __init__(self, parent=None, win_accent="#D0D0D0", auto_check=False):
        super().__init__(parent)
        self.setWindowTitle("About Dinoscreener")
        self.setFixedWidth(560)
        self.win_accent = win_accent
        self.contrast_text, self.hover_accent, self.press_accent = get_color_variants(self.win_accent)
        
        # Subpixel ClearType Antialiased Font Hierarchy
        ui_font = QFont(["Google Sans Flex", "Segoe UI Emoji", "Arial", "sans-serif"], 9)
        ui_font.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
        ui_font.setHintingPreference(QFont.HintingPreference.PreferNoHinting)
        self.setFont(ui_font)

        # Windows 11 DWM Mica / Glass Blur Backdrop Setup
        self.is_dwm_active = apply_windows_dwm_effects(self)
        QTimer.singleShot(0, lambda: apply_windows_dwm_effects(self))
            
        logo_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "app_icon.png")
        if getattr(sys, 'frozen', False):
            logo_path = os.path.join(sys._MEIPASS, "app_icon.png")
        if os.path.exists(logo_path):
            self.setWindowIcon(QIcon(os.path.join(os.path.dirname(logo_path), "app_icon_taskbar.png")))
        self.logo_path = logo_path
        
        bg_dialog = "rgba(18, 18, 18, 0.34)" if self.is_dwm_active else "#121212"
        bg_card = "rgba(26, 26, 26, 0.50)" if self.is_dwm_active else "#1A1A1A"
        bg_story = "rgba(0, 0, 0, 0.28)" if self.is_dwm_active else "rgba(0, 0, 0, 0.25)"
        
        self.setStyleSheet(f"""
            QDialog {{
                background-color: {bg_dialog};
            }}
            QLabel {{
                background: transparent;
                color: #FFFFFF;
                font-family: 'Google Sans Flex', 'Google Sans Flex', -apple-system, sans-serif;
            }}
            QFrame {{
                background: transparent;
            }}
            QFrame#aboutCard {{
                background: {bg_card};
                border: 1px solid rgba(255, 255, 255, 0.14);
                border-radius: 14px;
            }}
            QFrame#storyInnerBox {{
                background: {bg_story};
                border: 1px solid rgba(255, 255, 255, 0.06);
                border-radius: 10px;
            }}
            QPushButton#accentBtn {{
                background-color: {self.win_accent};
                color: {self.contrast_text};
                border: none;
                border-radius: 9px;
                font-weight: 600;
                font-size: 12px;
                padding: 8px 18px;
            }}
            QPushButton#accentBtn:hover {{
                background-color: {self.hover_accent};
            }}
            QPushButton#glassBtn {{
                background-color: rgba(255, 255, 255, 0.06);
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 9px;
                color: #FFFFFF;
                font-size: 12px;
                font-weight: 500;
                padding: 8px 18px;
            }}
            QPushButton#glassBtn:hover {{
                background-color: rgba(255, 255, 255, 0.12);
                border-color: rgba(255, 255, 255, 0.25);
            }}
            QProgressBar {{
                background-color: rgba(255, 255, 255, 0.08);
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 6px;
                text-align: center;
                color: #FFFFFF;
                font-size: 11px;
                font-weight: 600;
                height: 14px;
            }}
            QProgressBar::chunk {{
                background-color: {self.win_accent};
                border-radius: 5px;
            }}
        """)
        
        layout = QVBoxLayout(self)
        layout.setContentsMargins(24, 24, 24, 24)
        layout.setSpacing(14)
        
        # 1. Centered Symmetrical Header (Golden Ratio Balance)
        header_box = QVBoxLayout()
        header_box.setSpacing(5)
        header_box.setAlignment(Qt.AlignmentFlag.AlignCenter)
        
        logo_row = QHBoxLayout()
        logo_row.setAlignment(Qt.AlignmentFlag.AlignCenter)
        lbl_logo = AboutLogoButton()
        lbl_logo.setFixedSize(54, 54)
        lbl_logo.setIconSize(lbl_logo.size())
        lbl_logo_bg = "rgba(26, 26, 26, 0.50)" if self.is_dwm_active else "#1A1A1A"
        lbl_logo.setStyleSheet("background: transparent; border: none; padding: 0px;")
        if hasattr(self, 'logo_path') and os.path.exists(self.logo_path):
            lbl_logo.setIcon(QIcon(get_rounded_pixmap(self.logo_path, size=54, radius=14, dpr=lbl_logo.devicePixelRatioF())))
        logo_row.addWidget(lbl_logo)
        header_box.addLayout(logo_row)
        
        title_row = QHBoxLayout()
        title_row.setAlignment(Qt.AlignmentFlag.AlignCenter)
        title_row.setSpacing(10)
        lbl_title = QLabel(APP_NAME)
        lbl_title.setStyleSheet("background: transparent; font-size: 20px; font-weight: 700; color: #FFFFFF; letter-spacing: -0.3px;")
        title_row.addWidget(lbl_title)
        
        lbl_ver = QLabel(APP_VERSION)
        lbl_ver.setObjectName('versionBadge')
        lbl_ver.setStyleSheet(f"""
            background: #D1D1E5;
            color: #202733;
            border: 1px solid #D1D1E5;
            border-radius: 6px;
            font-size: 11px;
            font-weight: 700;
            padding: 2px 7px;
        """)
        title_row.addWidget(lbl_ver)
        header_box.addLayout(title_row)
        
        lbl_author = QLabel("Built by <b>Kushal :)</b> (@kushalarvindo)")
        lbl_author.setTextFormat(Qt.TextFormat.RichText)
        lbl_author.setAlignment(Qt.AlignmentFlag.AlignCenter)
        lbl_author.setStyleSheet("font-size: 12px; color: #A8A8A8;")
        header_box.addWidget(lbl_author)
        
        layout.addLayout(header_box)
        
        # 2. Card 1: Authentic Creator Story & Modes with Inset Inner Box
        card_story = QFrame()
        card_story.setObjectName("aboutCard")
        story_layout = QVBoxLayout(card_story)
        story_layout.setContentsMargins(18, 16, 18, 16)
        story_layout.setSpacing(12)
        
        lbl_story_title = QLabel("ABOUT")
        lbl_story_title.setStyleSheet("background: transparent; font-size: 10px; font-weight: 700; color: #858585; letter-spacing: 0.6px;")
        story_layout.addWidget(lbl_story_title)
        
        inner_box = QFrame()
        inner_box.setObjectName("storyInnerBox")
        inner_layout = QVBoxLayout(inner_box)
        inner_layout.setContentsMargins(18, 14, 18, 14)
        inner_layout.setSpacing(0)
        
        story_text = (
            '<p style="margin: 0 0 10px 0; line-height: 1.54;">'
            "✦ Hi, I'm Kushal! 👋 I wanted a screensaver that was simple, neat, and actually fun to look at, so I built <b>Dinoscreener</b>.</p>"
            '<p style="margin: 0 0 10px 0; line-height: 1.54;">'
            "✦ <b>4 cozy styles</b> in one: a playful <b>Jumping Dino</b>, a classic <b>Flip Clock</b>, and a clean <b>Rotary Clock</b> (inspired from the Pixel Watch) with weather & battery + <b>Ambient Mode</b>.</p>"
            '<p style="margin: 0; line-height: 1.54; color: #A8A8A8;">'
            "Hope it makes your desk smile! Ideas are always welcome 😊</p>"
        )
        lbl_story = QLabel(about_artwork(story_text))
        lbl_story.setTextFormat(Qt.TextFormat.RichText)
        lbl_story.setWordWrap(True)
        lbl_story.setStyleSheet("background: transparent; font-size: 11.5px; color: #D2D2D2;")
        inner_layout.addWidget(lbl_story)
        story_layout.addWidget(inner_box)
        
        # Mode Pills Row (Symmetrically centered and evenly spaced)
        story_layout.addLayout(about_mode_badges())
        layout.addWidget(card_story)
        
        # 3. Card 2: Updates (Symmetrical Layout with Material You Loader)
        layout.addWidget(self.build_updates_card(btn_spacing=10))
        layout.addWidget(PaletteStrip())
        
        # 4. Footer Row (Golden Ratio Balance & Outer Symmetry)
        footer_row = QHBoxLayout()
        
        self.btn_github = QPushButton("GitHub")
        self.btn_github.setObjectName("glassBtn")
        self.btn_github.setFixedWidth(100)
        self.btn_github.clicked.connect(lambda: QDesktopServices.openUrl(QUrl(APP_GITHUB_URL)))
        footer_row.addWidget(self.btn_github)
        
        footer_row.addStretch()
        
        btn_close = QPushButton("Close")
        btn_close.setObjectName("glassBtn")
        btn_close.setFixedWidth(100)
        btn_close.clicked.connect(self.close)
        footer_row.addWidget(btn_close)
        layout.addLayout(footer_row)
        
        self.latest_download_url = ""
        self.latest_tag = ""
        
        polish_controls(self, MATERIAL['primary'])
        if auto_check:
            self.check_updates_clicked(automatic=True)

    def paintEvent(self, event):
        opt = QStyleOption()
        opt.initFrom(self)
        p = QPainter(self)
        self.style().drawPrimitive(QStyle.PrimitiveElement.PE_Widget, opt, p, self)
        p.end()
        super().paintEvent(event)


# ==============================================================================
# INTERACTIVE FULLSCREEN STUDIO MODE (165Hz ZERO-LAG OBSIDIAN GLASS ARCHITECTURE)
# ==============================================================================

class SpatialGrabberBar(QWidget):
    """
    Apple visionOS-style spatial luminous pill grabber:
    Thin, futuristic glowing capsule bar with soft periwinkle ambient bloom.
    Features generous hit areas along screen borders so options reliably show on hover.
    Top: 64x5px horizontal capsule floating 14px from top edge.
    Left & Right: 5x64px vertical capsule floating 14px from screen border.
    """
    def __init__(self, studio, edge='left'):
        super().__init__(studio)
        self.studio = studio
        self.edge = edge  # 'left', 'top', 'right'
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.hovered = False
        if self.edge == 'top':
            self.setFixedSize(500, 36)
            self.setToolTip("Display & Atmosphere (Click or hover to toggle)")
        elif self.edge == 'left':
            self.setFixedSize(36, 400)
            self.setToolTip("Mode Settings (Click or hover to toggle)")
        else:
            self.setFixedSize(36, 400)
            self.setToolTip("System & Controls (Click or hover to toggle)")

    def enterEvent(self, event):
        super().enterEvent(event)
        if hasattr(self.studio, 'about_modal') and self.studio.about_modal.isVisible():
            return
        self.hovered = True
        self.update()
        if self.edge == 'left':
            self.studio.set_left_drawer_open(True)
        elif self.edge == 'top':
            self.studio.set_top_drawer_open(True)
        elif self.edge == 'right':
            self.studio.set_right_drawer_open(True)

    def leaveEvent(self, event):
        super().leaveEvent(event)
        self.hovered = False
        self.update()

    def mousePressEvent(self, event):
        super().mousePressEvent(event)
        if hasattr(self.studio, 'about_modal') and self.studio.about_modal.isVisible():
            return
        if self.edge == 'left':
            self.studio.set_left_drawer_open(not self.studio.left_open)
        elif self.edge == 'top':
            self.studio.set_top_drawer_open(not self.studio.top_open)
        elif self.edge == 'right':
            self.studio.set_right_drawer_open(not self.studio.right_open)

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        
        bloom_a = 120 if self.hovered else 50
        core_a = 255 if self.hovered else 175
        
        c_bloom = QColor(146, 164, 184, bloom_a)
        c_core = QColor(255, 255, 255, core_a)
        w, h = float(self.width()), float(self.height())
        p.setPen(Qt.PenStyle.NoPen)
        
        if self.edge == 'top':
            cx = w / 2.0
            cy = 14.0
            pill_rect = QRectF(cx - 32.0, cy - 2.5, 64.0, 5.0)
            glow_rect = QRectF(cx - 34.0, cy - 4.5, 68.0, 9.0)
            p.setBrush(c_bloom)
            p.drawRoundedRect(glow_rect, 4.5, 4.5)
            p.setBrush(c_core)
            p.drawRoundedRect(pill_rect, 2.5, 2.5)
        elif self.edge == 'left':
            cx = 14.0
            cy = h / 2.0
            pill_rect = QRectF(cx - 2.5, cy - 32.0, 5.0, 64.0)
            glow_rect = QRectF(cx - 4.5, cy - 34.0, 9.0, 68.0)
            p.setBrush(c_bloom)
            p.drawRoundedRect(glow_rect, 4.5, 4.5)
            p.setBrush(c_core)
            p.drawRoundedRect(pill_rect, 2.5, 2.5)
        else:
            cx = w - 14.0
            cy = h / 2.0
            pill_rect = QRectF(cx - 2.5, cy - 32.0, 5.0, 64.0)
            glow_rect = QRectF(cx - 4.5, cy - 34.0, 9.0, 68.0)
            p.setBrush(c_bloom)
            p.drawRoundedRect(glow_rect, 4.5, 4.5)
            p.setBrush(c_core)
            p.drawRoundedRect(pill_rect, 2.5, 2.5)
            
        p.end()


def render_frost_sample(studio, position, width, height):
    image = QImage(width, height, QImage.Format.Format_ARGB32_Premultiplied)
    image.fill(QColor('#000000'))
    painter = QPainter(image)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing)
    painter.scale(0.25, 0.25)
    painter.translate(-position.x(), -position.y())
    studio.clock.render_clock_canvas(painter, studio.width(), studio.height())
    painter.end()
    return image


def cache_frosted_backdrop(surface, studio, position, neutral=False, sample=None):
    started = time.perf_counter()
    width, height = max(1, surface.width()//4), max(1, surface.height()//4)
    if sample is None:
        image = render_frost_sample(studio, position, width, height)
    else:
        image = sample.copy(position.x()//4, position.y()//4, width, height)
    # Cascaded smooth resampling is a bounded low-resolution tent filter.
    soft = image.scaled(max(1,width//4),max(1,height//4),Qt.AspectRatioMode.IgnoreAspectRatio,Qt.TransformationMode.SmoothTransformation)
    if neutral:
        soft = soft.convertToFormat(QImage.Format.Format_Grayscale8)
    surface.frosted_backdrop = QPixmap.fromImage(soft.scaled(width,height,Qt.AspectRatioMode.IgnoreAspectRatio,Qt.TransformationMode.SmoothTransformation))
    surface.frosted_origin = QPoint(position)
    surface.frosted_updates = getattr(surface,"frosted_updates",0)+1
    surface.frosted_ms = (time.perf_counter()-started)*1000
    surface.update()


def paint_frosted_surface(painter, surface, radius):
    rect = QRectF(1,1,surface.width()-2,surface.height()-2)
    path = QPainterPath(); path.addRoundedRect(rect,radius,radius)
    painter.save();painter.setClipPath(path)
    painter.fillRect(rect,QColor('#111111'))
    backdrop = getattr(surface,'frosted_backdrop',None)
    if backdrop is not None:
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform)
        painter.drawPixmap(rect,backdrop,QRectF(backdrop.rect()))
    painter.fillRect(rect,QColor(24,24,24,170))
    sheen = QLinearGradient(0,0,0,surface.height())
    sheen.setColorAt(0,QColor(255,255,255,15));sheen.setColorAt(1,QColor(255,255,255,3))
    painter.fillRect(rect,sheen);painter.restore()
    painter.setBrush(Qt.BrushStyle.NoBrush)
    painter.setPen(QPen(QColor(255,255,255,45),1))
    painter.drawRoundedRect(rect,radius,radius)


class StudioDrawer(QFrame):
    """
    Floating Studio Obsidian Glass Drawer:
    Hosts the REAL, working Settings cards from SettingsDialog.
    Renders with deep obsidian-slate rounded background (QColor(26, 26, 26, 238))
    and a subtle 1px highlight rim border with 26px rounded corners.
    """
    def __init__(self, studio, win_accent, check_icon_path, fixed_w, fixed_h):
        super().__init__(studio)
        self.studio = studio
        self.fixed_w = fixed_w
        self.fixed_h = fixed_h
        self.setFixedSize(fixed_w, fixed_h)
        self.setObjectName("studioDrawer")
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        
        self.setStyleSheet(f"""
            QFrame#studioDrawer {{
                background: transparent;
                border: none;
            }}
            QFrame#bentoCard {{
                background: transparent;
                border: none;
            }}
            QLabel {{
                background: transparent;
                color: #FFFFFF;
                font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
            }}
            QCheckBox {{
                background: transparent;
                color: #D2D2D2;
                font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
                font-size: 11.5px;
                spacing: 8px;
            }}
            QCheckBox:focus {{ color: #FFFFFF; }}
            QCheckBox::indicator:focus {{ border: 2px solid #FFFFFF; }}
            QCheckBox:hover {{
                color: #FFFFFF;
            }}
            QCheckBox::indicator {{
                width: 17px;
                height: 17px;
                border: 1px solid rgba(255, 255, 255, 0.22);
                border-radius: 6px;
                background: rgba(255, 255, 255, 0.05);
            }}
            QCheckBox::indicator:hover {{
                border-color: rgba(255, 255, 255, 0.45);
                background: rgba(255, 255, 255, 0.09);
            }}
            QCheckBox::indicator:checked {{
                background-color: {win_accent};
                border-color: {win_accent};
                border-radius: 6px;
                image: url("{check_icon_path}");
            }}
            QSlider::groove:horizontal {{
                border: none;
                height: 4px;
                background: rgba(255, 255, 255, 0.12);
                border-radius: 2px;
            }}
            QSlider::sub-page:horizontal {{
                background: {win_accent};
                border-radius: 2px;
            }}
            QSlider::handle:horizontal {{
                background: #FFFFFF;
                border: 2px solid {win_accent};
                width: 14px;
                margin-top: -5px;
                margin-bottom: -5px;
                border-radius: 7px;
            }}
            QComboBox {{
                background: rgba(255, 255, 255, 0.08);
                border: 1px solid rgba(255, 255, 255, 0.14);
                border-radius: 7px;
                color: #FFFFFF;
                padding: 2px 8px;
                font-size: 11px;
            }}
            QComboBox QAbstractItemView {{
                background-color: #1A1A1A;
                border: 1px solid rgba(255, 255, 255, 0.15);
                border-radius: 6px;
                color: #FFFFFF;
                selection-background-color: {win_accent};
            }}
        """)
        
        self.drawer_layout = QVBoxLayout(self)
        self.drawer_layout.setContentsMargins(12, 12, 12, 12)
        self.drawer_layout.setSpacing(0)
        self.card = None

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        paint_frosted_surface(painter,self,26)
        painter.end()

    def set_card(self, card):
        self.card = card
        self.studio.settings.cards_row.removeWidget(card)
        card.setParent(self)
        card.setAutoFillBackground(False)
        self.drawer_layout.addWidget(card)
        card.show()
        self.fit_content()

    def fit_content(self):
        if self.card is None:
            return
        self.card.layout().activate()
        hint = self.card.layout().minimumSize().expandedTo(self.card.sizeHint()).expandedTo(self.card.minimumSize())
        self.fixed_w = max(self.fixed_w, hint.width()+24)
        self.fixed_h = max(120, hint.height()+24)
        self.setFixedSize(self.fixed_w, self.fixed_h)



class StudioAboutModal(ContentHeightAbout, QFrame):
    """
    In-Canvas Spatial Glass About Modal:
    Zero external Win32 dialogs, 100% stable frameless window activation,
    with 26px rounded corners, deep obsidian glass styling, and smooth fade transitions.
    """
    def __init__(self, studio):
        super().__init__(studio)
        self.studio = studio
        self.setFixedWidth(540)
        self.setObjectName("studioAboutModal")
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        
        # Subpixel ClearType antialiased font hierarchy
        ui_font = QFont(["Google Sans Flex", "Segoe UI Emoji", "Arial", "sans-serif"], 9)
        ui_font.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
        ui_font.setHintingPreference(QFont.HintingPreference.PreferNoHinting)
        self.setFont(ui_font)
        
        self.win_accent = self.studio.win_accent
        self.contrast_text, self.hover_accent, self.press_accent = get_color_variants(self.win_accent)
        
        self.setStyleSheet(f"""
            QFrame#studioAboutModal {{
                background: transparent;
                border: none;
            }}
            QLabel {{
                background: transparent;
                color: #FFFFFF;
                font-family: 'Google Sans Flex', 'Google Sans Flex', -apple-system, sans-serif;
            }}
            QFrame#aboutCard {{
                background: rgba(255, 255, 255, 0.04);
                border: 1px solid rgba(255, 255, 255, 0.08);
                border-radius: 8px;
            }}
            QFrame#storyInnerBox {{
                background: rgba(0, 0, 0, 0.28);
                border: 1px solid rgba(255, 255, 255, 0.06);
                border-radius: 12px;
            }}
            QPushButton#accentBtn {{
                background-color: {self.win_accent};
                color: {self.contrast_text};
                border: none;
                border-radius: 12px;
                font-weight: 600;
                font-size: 11.5px;
                padding: 6px 16px;
            }}
            QPushButton#accentBtn:hover {{
                background-color: {self.hover_accent};
            }}
            QPushButton#glassBtn {{
                background-color: rgba(255, 255, 255, 0.06);
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 12px;
                color: #FFFFFF;
                font-size: 11.5px;
                font-weight: 500;
                padding: 6px 16px;
            }}
            QPushButton#glassBtn:hover {{
                background-color: rgba(255, 255, 255, 0.12);
                border-color: rgba(255, 255, 255, 0.25);
            }}
            QPushButton#closeIconBtn {{
                background: transparent;
                border: none;
                color: #A8A8A8;
                font-size: 14px;
                font-weight: bold;
                border-radius: 14px;
            }}
            QPushButton#closeIconBtn:hover {{
                color: #FFFFFF;
                background: rgba(255, 255, 255, 0.10);
            }}
            QProgressBar {{
                background-color: rgba(255, 255, 255, 0.08);
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 6px;
                text-align: center;
                color: #FFFFFF;
                font-size: 11px;
                font-weight: 600;
                height: 14px;
            }}
            QProgressBar::chunk {{
                background-color: {self.win_accent};
                border-radius: 5px;
            }}
        """)
        
        main_layout = QVBoxLayout(self)
        main_layout.setContentsMargins(24, 24, 24, 24)
        main_layout.setSpacing(12)
        
        # Header Row
        top_bar = QHBoxLayout()
        top_bar.setContentsMargins(0, 0, 0, 0)
        
        close_size = 36
        top_bar.setSpacing(0)
        top_bar.addSpacing(close_size)
        
        top_bar.addStretch()
        
        header_center = QVBoxLayout()
        header_center.setSpacing(4)
        header_center.setAlignment(Qt.AlignmentFlag.AlignCenter)
        
        logo_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "app_icon.png")
        if getattr(sys, 'frozen', False):
            logo_path = os.path.join(sys._MEIPASS, "app_icon.png")
        self.logo_path = logo_path
        
        lbl_logo = AboutLogoButton()
        lbl_logo.setFixedSize(48, 48)
        lbl_logo.setIconSize(lbl_logo.size())
        lbl_logo.setStyleSheet("background: transparent; border: none; padding: 0px;")
        if os.path.exists(logo_path):
            lbl_logo.setIcon(QIcon(get_rounded_pixmap(logo_path, size=48, radius=12, dpr=lbl_logo.devicePixelRatioF())))
        logo_box = QHBoxLayout()
        logo_box.setAlignment(Qt.AlignmentFlag.AlignCenter)
        logo_box.addWidget(lbl_logo)
        header_center.addLayout(logo_box)
        
        title_row = QHBoxLayout()
        title_row.setAlignment(Qt.AlignmentFlag.AlignCenter)
        title_row.setSpacing(10)
        lbl_title = QLabel(APP_NAME)
        lbl_title.setStyleSheet("background: transparent; font-size: 19px; font-weight: 700; color: #FFFFFF; letter-spacing: -0.3px;")
        title_row.addWidget(lbl_title)
        
        lbl_ver = QLabel(APP_VERSION)
        lbl_ver.setObjectName('versionBadge')
        lbl_ver.setStyleSheet(f"""
            background: #D1D1E5;
            color: #202733;
            border: 1px solid #D1D1E5;
            border-radius: 6px;
            font-size: 10.5px;
            font-weight: 700;
            padding: 2px 7px;
        """)
        title_row.addWidget(lbl_ver)
        header_center.addLayout(title_row)
        
        lbl_author = QLabel("Built by <b>Kushal :)</b> (@kushalarvindo)")
        lbl_author.setTextFormat(Qt.TextFormat.RichText)
        lbl_author.setAlignment(Qt.AlignmentFlag.AlignCenter)
        lbl_author.setStyleSheet("font-size: 11.5px; color: #A8A8A8;")
        header_center.addWidget(lbl_author)
        
        top_bar.addLayout(header_center)
        top_bar.addStretch()
        
        btn_close_top = QPushButton()
        btn_close_top.setObjectName("closeIconBtn")
        btn_close_top.setFixedSize(close_size, close_size)
        btn_close_top.setAccessibleName('Close About')
        btn_close_top.setToolTip('Close About (Esc)')
        btn_close_top.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_close_top.clicked.connect(self.studio.hide_about)
        top_bar.addWidget(btn_close_top, 0, Qt.AlignmentFlag.AlignTop)
        
        main_layout.addLayout(top_bar)
        
        # 1. Card 1: Story & Modes
        card_story = QFrame()
        card_story.setObjectName("aboutCard")
        story_layout = QVBoxLayout(card_story)
        story_layout.setContentsMargins(16, 12, 16, 12)
        story_layout.setSpacing(10)
        
        lbl_story_title = QLabel("ABOUT")
        lbl_story_title.setStyleSheet("background: transparent; font-size: 10px; font-weight: 700; color: #858585; letter-spacing: 0.6px;")
        story_layout.addWidget(lbl_story_title)
        
        inner_box = QFrame()
        inner_box.setObjectName("storyInnerBox")
        inner_layout = QVBoxLayout(inner_box)
        inner_layout.setContentsMargins(14, 10, 14, 10)
        inner_layout.setSpacing(0)
        
        story_text = (
            '<p style="margin: 0 0 8px 0; line-height: 1.5;">'
            "✦ Hi, I'm Kushal! 👋 I wanted a screensaver that was simple, neat, and actually fun to look at, so I built <b>Dinoscreener</b>.</p>"
            '<p style="margin: 0 0 8px 0; line-height: 1.5;">'
            "✦ <b>4 cozy styles</b> in one: a playful <b>Jumping Dino</b>, a classic <b>Flip Clock</b>, and a clean <b>Rotary Clock</b> (inspired from the Pixel Watch) with weather & battery + <b>Ambient Mode</b>.</p>"
            '<p style="margin: 0; line-height: 1.5; color: #A8A8A8;">'
            "Hope it makes your desk smile! Ideas are always welcome 😊</p>"
        )
        lbl_story = QLabel(about_artwork(story_text))
        lbl_story.setTextFormat(Qt.TextFormat.RichText)
        lbl_story.setWordWrap(True)
        lbl_story.setStyleSheet("background: transparent; font-size: 11px; color: #D2D2D2;")
        inner_layout.addWidget(lbl_story)
        story_layout.addWidget(inner_box)
        
        story_layout.addLayout(about_mode_badges())
        main_layout.addWidget(card_story)
        
        # 2. Card 2: Status & Updates
        main_layout.addWidget(self.build_updates_card(btn_spacing=8))
        main_layout.addWidget(PaletteStrip())
        
        # 3. Footer
        footer_row = QHBoxLayout()
        self.btn_github = QPushButton("GitHub")
        self.btn_github.setObjectName("glassBtn")
        self.btn_github.setFixedWidth(90)
        self.btn_github.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_github.clicked.connect(lambda: QDesktopServices.openUrl(QUrl(APP_GITHUB_URL)))
        footer_row.addWidget(self.btn_github)
        
        footer_row.addStretch()
        
        btn_close = QPushButton("Close")
        btn_close.setObjectName("glassBtn")
        btn_close.setFixedWidth(90)
        btn_close.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_close.clicked.connect(self.studio.hide_about)
        footer_row.addWidget(btn_close)
        main_layout.addLayout(footer_row)
        
        self.latest_download_url = ""
        self.latest_tag = ""

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        paint_frosted_surface(painter,self,26)
        painter.end()

    def show_modal(self):
        if hasattr(self.studio.settings, 'latest_update_info') and self.studio.settings.latest_update_info:
            latest_tag, body, download_url = self.studio.settings.latest_update_info
            self.on_update_result(True, latest_tag, body, download_url)
        self._fit_height()
        cache_frosted_backdrop(self,self.studio,self.pos())
        if not hasattr(self, '_modal_opacity'):
            self._modal_opacity = QGraphicsOpacityEffect(self)
            self.setGraphicsEffect(self._modal_opacity)
            self._modal_anim = QVariantAnimation(self)
            self._modal_anim.setDuration(180)
            self._modal_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
            self._modal_anim.valueChanged.connect(self._on_modal_anim)
            self._modal_anim.finished.connect(self._on_modal_anim_finished)
        self._modal_closing = False
        self._modal_target_y = (self.studio.height() - self.height()) // 2
        self._modal_opacity.setOpacity(0.0)
        self.move(self.x(), max(16, self._modal_target_y - 12))
        self.show()
        self.raise_()
        self.studio.action_dock.raise_()
        self.setFocus()
        self._modal_anim.stop()
        self._modal_anim.setStartValue(0.0)
        self._modal_anim.setEndValue(1.0)
        self._modal_anim.start()

    def _on_modal_anim(self, val):
        v = float(val)
        self._modal_opacity.setOpacity(v)
        target_y = getattr(self, '_modal_target_y', (self.studio.height() - self.height()) // 2)
        self.move(self.x(), int(round(target_y - 12 * (1.0 - v))))

    def _on_modal_anim_finished(self):
        if getattr(self, '_modal_closing', False):
            self._modal_closing = False
            self.hide()
            if hasattr(self.studio, 'setFocus'):
                self.studio.setFocus()

    def hide_modal(self):
        if not hasattr(self, '_modal_anim') or not self.isVisible():
            self.hide()
            if hasattr(self.studio, 'setFocus'):
                self.studio.setFocus()
            return
        self._modal_closing = True
        self._modal_target_y = (self.studio.height() - self.height()) // 2
        self._modal_anim.stop()
        self._modal_anim.setStartValue(self._modal_opacity.opacity())
        self._modal_anim.setEndValue(0.0)
        self._modal_anim.start()


class StudioInfoButton(QPushButton):
    def __init__(self, studio):
        super().__init__(studio)
        self.studio = studio
        self._has_update = False
        self.setFixedSize(42, 42)
        self.setObjectName("studioInfoBtn")
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setIcon(get_or_create_info_duotone_icon(self.studio.win_accent))
        self.setIconSize(QSize(22, 22))
        self.setToolTip("About, version & updates")
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet("""
            QPushButton#studioInfoBtn {
                background: transparent;
                border: none;
            }
        """)
        self.clicked.connect(self.studio.toggle_about)

    def set_has_update(self, available):
        available = bool(available)
        if self._has_update == available:
            return
        self._has_update = available
        self.setToolTip("About, version & updates (Update available)" if available else "About, version & updates")
        self.update()

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        w, h = float(self.width()), float(self.height())
        bg_col = QColor(40, 40, 40, 245) if self.underMouse() else QColor(26, 26, 26, 238)
        border_col = QColor(255, 255, 255, 60) if self.underMouse() else QColor(255, 255, 255, 26)
        p.setBrush(bg_col)
        p.setPen(QPen(border_col, 1.0))
        p.drawEllipse(QRectF(1.0, 1.0, w - 2.0, h - 2.0))
        p.end()
        super().paintEvent(event)
        if self._has_update:
            dot_p = QPainter(self)
            dot_p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
            dot_p.setBrush(QColor(self.studio.win_accent or MATERIAL['primary']))
            dot_p.setPen(QPen(QColor(24, 25, 28), 1.5))
            dot_p.drawEllipse(QRectF(w - 11.5, 5.5, 7.0, 7.0))
            dot_p.end()


class StudioActionDock(QFrame):
    def __init__(self, studio):
        super().__init__(studio)
        self.studio = studio
        self.setFixedSize(330, 44)
        self.setObjectName("studioDock")
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        
        self.setStyleSheet("""
            QFrame#studioDock {
                background: transparent;
                border: none;
            }
            QPushButton {
                font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
            }
        """)
        layout = QHBoxLayout(self)
        layout.setContentsMargins(6, 6, 6, 6)
        layout.setSpacing(6)
        
        # 1. Reset Defaults
        self.btn_reset = QPushButton("Reset Defaults")
        self.btn_reset.setFixedSize(132, 32)
        self.btn_reset.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_reset.setStyleSheet("""
            QPushButton {
                background: transparent;
                color: #A8A8A8;
                border: none;
                border-radius: 8px;
                padding: 0px;
                font-size: 11.5px;
                font-weight: 500;
            }
            QPushButton:hover {
                color: #F87171;
                background: rgba(239, 68, 68, 0.12);
            }
        """)
        self.btn_reset.clicked.connect(self.studio.reset_defaults_clicked)
        layout.addWidget(self.btn_reset)
        
        # 2. Apply button
        self.btn_apply = QPushButton("Apply")
        self.btn_apply.setFixedSize(94, 32)
        self.btn_apply.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_apply.setStyleSheet(f"""
            QPushButton {{
                background-color: {self.studio.win_accent};
                color: {self.studio.contrast_text};
                border: 1px solid rgba(255, 255, 255, 0.20);
                border-radius: 8px;
                font-weight: 600;
                font-size: 11.5px;
                padding: 0px;
            }}
            QPushButton:hover {{
                background-color: {self.studio.hover_accent};
            }}
        """)
        self.btn_apply.clicked.connect(self.studio.apply_clicked)
        layout.addWidget(self.btn_apply)
        
        # 3. Exit button
        self.btn_exit = QPushButton("Exit")
        self.btn_exit.setFixedSize(80, 32)
        self.btn_exit.setToolTip("Return to settings (F11)")
        self.btn_exit.setAccessibleName("Exit fullscreen Studio")
        self.btn_exit.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_exit.setStyleSheet("""
            QPushButton {
                background: rgba(255, 255, 255, 0.08);
                color: #D2D2D2;
                border: 1px solid rgba(255, 255, 255, 0.14);
                border-radius: 8px;
                font-weight: 500;
                font-size: 11.5px;
                padding: 0px;
            }
            QPushButton:hover {
                background: rgba(255, 255, 255, 0.16);
                color: #FFFFFF;
                border-color: rgba(255, 255, 255, 0.28);
            }
        """)
        self.btn_exit.clicked.connect(self.studio.close_studio)
        layout.addWidget(self.btn_exit)

    def configure_dock_buttons(self):
        """Restore concentric rounded-rectangle radii and uniform Studio icon sizing after polish_controls."""
        for button, width, spec in (
            (self.btn_reset, 132, (False, True, 8)),
            (self.btn_apply, 94, (True, False, 8)),
            (self.btn_exit, 80, (False, False, 8)),
        ):
            button.setFixedSize(width, 32)
            button.setIconSize(QSize(16, 16))
            button._material_surface = spec
            button._bevel_key = None
            button.update()

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        w, h = float(self.width()), float(self.height())
        paint_frosted_surface(p, self, 14)
        p.end()
        super().paintEvent(event)


class FullscreenStudioMode(QWidget):
    """
    Interactive Fullscreen Studio Mode:
    Live-edit all screensaver settings in fullscreen with the REAL Settings cards,
    minimalist Apple visionOS spatial luminous grabber bars, and 165Hz zero-lag obsidian glass cards.
    """
    def __init__(self, settings_dialog):
        super().__init__()
        self.settings = settings_dialog
        self._closing = False
        self._exit_press = False
        self.win_accent = self.settings.win_accent
        self.contrast_text, self.hover_accent, self.press_accent = get_color_variants(self.win_accent)
        check_icon_path = get_or_create_check_icon(self.contrast_text)
        
        self.setWindowTitle("Dinoscreener Fullscreen Studio")
        self.setWindowFlags(Qt.WindowType.Window | Qt.WindowType.FramelessWindowHint)
        self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose, True)
        self.setObjectName("fullscreenStudioRoot")
        self.setStyleSheet("QWidget#fullscreenStudioRoot { background-color: #000000; }")
        self.setMouseTracking(True)
        self.setAcceptDrops(True)
        
        # 1. Embedded Screensaver Canvas: TRUE FULLSCREEN MODE, Parented, Edge-to-Edge
        self.clock = CrispAestheticFlipClock(
            accent_color=self.settings.config.get("accent_color", self.win_accent),
            enable_win_key=self.settings.win_cb.isChecked(),
            strict_exit=True,
            show_info=self.settings.show_weather_cb.isChecked() or self.settings.show_battery_cb.isChecked(),
            show_weather=self.settings.show_weather_cb.isChecked(),
            show_battery=self.settings.show_battery_cb.isChecked(),
            use_fahrenheit=self.settings.fahrenheit_cb.isChecked(),
            ambient_mode=self.settings.preview.ambient_preference,
            flip_ambient_lock=self.settings.preview.flip_ambient_lock,
            flip_ambient_mode=self.settings.preview.flip_ambient_mode,
            preview_mode=False,
            brightness=self.settings.bright_slider.value(),
            clock_style=self.settings.preview.clock_style,
            full_config=self.settings.config,
            clock_scales=dict(self.settings.preview.clock_scales),
            use_24hr=self.settings.use_24hr_cb.isChecked(),
            leading_zeros=dict(self.settings.preview.leading_zeros),
            ignore_media_keys=self.settings.ignore_media_cb.isChecked(),
            dino_font=getattr(self.settings.preview, 'dino_font', "Bungee"),
            primary_font=getattr(self.settings, 'primary_font', ""),
            character_type=getattr(self.settings.preview, 'character_type', "dino"),
            custom_character_image=getattr(self.settings, 'custom_character_image', ""),
            live_weather=self.settings.show_weather_cb.isChecked(),
            pixel_shift=self.settings.pixel_shift_cb.isChecked(),
            hourly_chime=self.settings.hourly_chime_cb.isChecked(),
            chime_preset=self.settings.chime_sound_cb.currentData() if hasattr(self.settings, 'chime_sound_cb') else "acoustic_bell",
            chime_volume=self.settings.chime_vol_slider.value() if hasattr(self.settings, 'chime_vol_slider') else 45,
            custom_chime_path=getattr(self.settings, "custom_chime_path", ""),
            parent=self,
            studio_mode=True
        )
        self.clock.last_clock_style = self.settings.preview.last_clock_style
        self.clock.rainbow_cycle = self.settings.preview.rainbow_cycle
        self.clock.setMouseTracking(True)
        self.clock.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.clock.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.clock.lower()
        
        # 2. Floating HUD Elements
        self.btn_info = StudioInfoButton(self)
        self.btn_info.set_has_update(bool(getattr(self.settings, 'latest_update_info', None)))
        self.action_dock = StudioActionDock(self)
        polish_controls(self.action_dock, self.win_accent)
        self.action_dock.configure_dock_buttons()
        
        self.mode_capsule = CollapsibleModeCapsule(win_accent=self.win_accent, parent=self)
        self.mode_capsule.studio_glass = True
        self.mode_capsule.setStyleSheet('QFrame#capsuleFrame { background: transparent; border: none; }')
        self.mode_capsule.set_current_mode(self.clock.clock_style)
        self.mode_capsule.on_mode_changed = self.on_studio_mode_changed
        self.mode_capsule.on_width_changed = self._recenter_mode_capsule
        
        # 3. Real Working Drawers: Hosting the ACTUAL Settings cards
        self.left_drawer = StudioDrawer(self, self.win_accent, check_icon_path, 340, 316)
        self.top_drawer = StudioDrawer(self, self.win_accent, check_icon_path, 350, 270)
        self.right_drawer = StudioDrawer(self, self.win_accent, check_icon_path, 280, 216)
        
        self.left_drawer.set_card(self.settings.card_mode)
        self.top_drawer.set_card(self.settings.card_disp)
        self.right_drawer.set_card(self.settings.card_sys)
        
        # 4. Apple visionOS Spatial Luminous Grabber Bars
        self.left_grabber = SpatialGrabberBar(self, edge='left')
        self.top_grabber = SpatialGrabberBar(self, edge='top')
        self.right_grabber = SpatialGrabberBar(self, edge='right')
        
        # 5. In-Canvas About Modal (Zero window focus deactivation)
        self.about_modal = StudioAboutModal(self)
        self.about_modal.hide()
        polish_controls(self.about_modal, self.win_accent)
        
        # State tracking
        self.left_open = False
        self.top_open = False
        self.right_open = False
        
        # Position animations
        self.anim_left = DisplayPositionAnimation(self.left_drawer, b"pos", self)
        self.anim_left.setDuration(260)
        self.anim_left.setEasingCurve(QEasingCurve.Type.OutQuart)
        
        self.anim_top = DisplayPositionAnimation(self.top_drawer, b"pos", self)
        self.anim_top.setDuration(260)
        self.anim_top.setEasingCurve(QEasingCurve.Type.OutQuart)
        
        self.anim_right = DisplayPositionAnimation(self.right_drawer, b"pos", self)
        self.anim_right.setDuration(260)
        self.anim_right.setEasingCurve(QEasingCurve.Type.OutQuart)

        self.exit_shortcut = QShortcut(QKeySequence("F11"), self)
        self.exit_shortcut.activated.connect(self.close_studio)
        self.apply_feedback_timer = QTimer(self)
        self.apply_feedback_timer.setSingleShot(True)
        self.apply_feedback_timer.timeout.connect(self.restore_apply_button)
        self.backdrop_refresh = QTimer(self)
        self.backdrop_refresh.setSingleShot(True)
        self.backdrop_refresh.timeout.connect(self.refresh_frosted_panels)
        for animation in (self.anim_left,self.anim_top,self.anim_right):
            animation.finished.connect(self.refresh_frosted_panels)
        QApplication.instance().installEventFilter(self)


    def eventFilter(self, watched, event):
        if (isinstance(QApplication.activeModalWidget(), LockNotice) or self._closing or not self.isVisible() or not isinstance(watched, QWidget)
                or not (watched is self or self.isAncestorOf(watched))):
            return super().eventFilter(watched, event)
        kind = event.type()
        if kind not in (QEvent.Type.MouseMove, QEvent.Type.MouseButtonPress, QEvent.Type.MouseButtonRelease):
            return super().eventFilter(watched, event)
        point = event.globalPosition().toPoint()
        capsule = self.mode_capsule
        inside_capsule = capsule.rect().contains(capsule.mapFromGlobal(point))
        modal_open = self.about_modal.isVisible()
        if kind == QEvent.Type.MouseButtonPress and self.settings.reset_state == 1:
            reset = self.action_dock.btn_reset
            if not reset.rect().contains(reset.mapFromGlobal(point)):
                self.settings.set_reset_state(0)
        if not modal_open and not getattr(self, "_forwarding_input", False) and (watched is self or watched is self.clock or self.clock.isAncestorOf(watched)):
            receiver = getattr(self, '_drawer_mouse_receiver', None)
            if kind == QEvent.Type.MouseButtonPress:
                receiver = None
                for edge in ('left','top','right'):
                    drawer = getattr(self, edge+'_drawer')
                    if getattr(self, edge+'_open'):
                        child = drawer.childAt(drawer.mapFromGlobal(point))
                        if isinstance(child,(NativePushButton,QCheckBox,QSlider,QComboBox,PercentageField)) and child.isEnabled():
                            receiver = child
                            break
                self._drawer_mouse_receiver = receiver
            if receiver is not None:
                from PyQt6.QtGui import QMouseEvent
                if kind == QEvent.Type.MouseButtonRelease:
                    self._drawer_mouse_receiver = None
                local = QPointF(receiver.mapFromGlobal(point))
                forwarded = QMouseEvent(kind, local, event.globalPosition(), event.button(), event.buttons(), event.modifiers())
                self._forwarding_input = True
                try:
                    QApplication.sendEvent(receiver, forwarded)
                finally:
                    self._forwarding_input = False
                return True
        if kind == QEvent.Type.MouseMove:
            if not modal_open:
                if inside_capsule:
                    capsule.expand()
                elif not capsule.rect().adjusted(-8,-8,8,8).contains(capsule.mapFromGlobal(point)):
                    capsule.collapse()
            return super().eventFilter(watched, event)
        if event.button() != Qt.MouseButton.LeftButton:
            return super().eventFilter(watched, event)
        targets = [self.btn_info]
        if modal_open:
            targets.extend(self.about_modal.findChildren(NativePushButton))
        else:
            targets.extend((self.action_dock.btn_reset, self.action_dock.btn_apply, self.action_dock.btn_exit))
            if capsule.stack.currentIndex() == 1:
                targets.extend(capsule.mode_buttons)
        target = next((button for button in targets if button.isEnabled() and button.isVisible()
                       and button.rect().contains(button.mapFromGlobal(point))
                       and (button not in capsule.mode_buttons or inside_capsule)), None)
        if target is None and inside_capsule and not modal_open:
            target = capsule
        if kind == QEvent.Type.MouseButtonPress:
            focused = QApplication.focusWidget()
            if isinstance(focused, PercentageField) and target is not None:
                focused.commit()
                focused.clearFocus()
            self._hud_pressed = target
            if target is not None:
                if isinstance(target, (NativePushButton, QCheckBox)):
                    target.setDown(True)
                return True
        else:
            pressed = getattr(self, '_hud_pressed', None)
            self._hud_pressed = None
            if pressed is not None:
                if isinstance(pressed, (NativePushButton, QCheckBox)):
                    pressed.setDown(False)
                if target is pressed:
                    if pressed is capsule:
                        capsule.expand()
                    else:
                        pressed.click()
                return True
        return super().eventFilter(watched, event)

    def refresh_frosted_panels(self):
        if self._closing:return
        sample = None
        if self.clock.clock_style != 0:
            sample = render_frost_sample(self, QPoint(), (self.width()+3)//4, (self.height()+3)//4)
        for surface in (self.mode_capsule, self.action_dock):
            cache_frosted_backdrop(surface, self, surface.pos(), neutral=True, sample=sample)
        for opened,drawer,animation in ((self.left_open,self.left_drawer,self.anim_left),(self.top_open,self.top_drawer,self.anim_top),(self.right_open,self.right_drawer,self.anim_right)):
            if opened:
                # A debounced refresh during the slide must sample the final panel
                # location, not its temporary off-screen animation position.
                position = animation.endValue() if animation.state()==QPropertyAnimation.State.Running else drawer.pos()
                cache_frosted_backdrop(drawer,self,position,sample=sample)
        if self.about_modal.isVisible():cache_frosted_backdrop(self.about_modal,self,self.about_modal.pos(),sample=sample)

    def _recenter_mode_capsule(self, w=None):
        if w is None:
            w = self.mode_capsule.width()
        sw = self.width()
        sh = self.height()
        bottom = sh - 32
        if (sw + self.mode_capsule._expanded_width)//2 + 8 > self.action_dock.x():
            bottom = self.action_dock.y() - 8
        self.mode_capsule.move((sw - w)//2, bottom - self.mode_capsule.height())
        if hasattr(self, 'backdrop_refresh'):
            self.backdrop_refresh.start(180)

    def on_studio_mode_changed(self, idx):
        self.settings.set_mode(idx)

    def resizeEvent(self, event):
        super().resizeEvent(event)
        sw, sh = self.width(), self.height()
        
        self.clock.setGeometry(0, 0, sw, sh)
        for drawer in (self.left_drawer, self.top_drawer, self.right_drawer):
            drawer.fit_content()
        
        self.btn_info.move(sw - self.btn_info.width() - 32, 32)
        self.btn_info.raise_()
        
        dock_w = self.action_dock.width()
        dock_h = self.action_dock.height()
        self.action_dock.move(sw - dock_w - 32, sh - dock_h - 32)
        self.action_dock.raise_()
        
        cw = self.mode_capsule.width()
        self._recenter_mode_capsule(cw)
        self.mode_capsule.raise_()
        
        self.left_grabber.move(0, (sh - self.left_grabber.height()) // 2)
        self.top_grabber.move((sw - self.top_grabber.width()) // 2, 0)
        self.right_grabber.move(sw - self.right_grabber.width(), (sh - self.right_grabber.height()) // 2)
        self.left_grabber.raise_()
        self.top_grabber.raise_()
        self.right_grabber.raise_()
        
        if hasattr(self, 'about_modal'):
            self.about_modal._fit_height()
            if self.about_modal.isVisible():
                self.about_modal.raise_()
        
        if self.left_open:
            self.left_drawer.move(24, (sh - self.left_drawer.height()) // 2)
        else:
            self.left_drawer.move(-self.left_drawer.width() - 20, (sh - self.left_drawer.height()) // 2)
            
        if self.top_open:
            self.top_drawer.move((sw - self.top_drawer.width()) // 2, 24)
        else:
            self.top_drawer.move((sw - self.top_drawer.width()) // 2, -self.top_drawer.height() - 20)
            
        if self.right_open:
            self.right_drawer.move(sw - self.right_drawer.width() - 24, (sh - self.right_drawer.height()) // 2)
        else:
            self.right_drawer.move(sw + 20, (sh - self.right_drawer.height()) // 2)
        self.action_dock.raise_()
        if hasattr(self,"backdrop_refresh"):self.backdrop_refresh.start(80)

    def set_left_drawer_open(self, open_state):
        if self.left_open == open_state:
            return
        if open_state:
            self.set_top_drawer_open(False)
            self.set_right_drawer_open(False)
            
        self.left_open = open_state
        sh = self.height()
        target_pos = QPoint(24, (sh - self.left_drawer.height()) // 2) if open_state else QPoint(-self.left_drawer.width() - 20, (sh - self.left_drawer.height()) // 2)
        
        if open_state:
            cache_frosted_backdrop(self.left_drawer,self,target_pos)
        self.anim_left.stop()
        self.anim_left.setStartValue(self.left_drawer.pos())
        self.anim_left.setEndValue(target_pos)
        self.anim_left.start()
        
        if open_state:
            self.left_drawer.raise_()
            self.action_dock.raise_()

    def set_top_drawer_open(self, open_state):
        if self.top_open == open_state:
            return
        if open_state:
            self.set_left_drawer_open(False)
            self.set_right_drawer_open(False)
            self.top_drawer.fit_content()
            
        self.top_open = open_state
        sw = self.width()
        target_pos = QPoint((sw - self.top_drawer.width()) // 2, 24) if open_state else QPoint((sw - self.top_drawer.width()) // 2, -self.top_drawer.height() - 20)
        
        if open_state:
            cache_frosted_backdrop(self.top_drawer,self,target_pos)
        self.anim_top.stop()
        self.anim_top.setStartValue(self.top_drawer.pos())
        self.anim_top.setEndValue(target_pos)
        self.anim_top.start()
        
        if open_state:
            self.top_drawer.raise_()
            self.action_dock.raise_()

    def set_right_drawer_open(self, open_state):
        if self.right_open == open_state:
            return
        if open_state:
            self.set_left_drawer_open(False)
            self.set_top_drawer_open(False)
            
        self.right_open = open_state
        sw, sh = self.width(), self.height()
        target_pos = QPoint(sw - self.right_drawer.width() - 24, (sh - self.right_drawer.height()) // 2) if open_state else QPoint(sw + 20, (sh - self.right_drawer.height()) // 2)
        
        if open_state:
            cache_frosted_backdrop(self.right_drawer,self,target_pos)
        self.anim_right.stop()
        self.anim_right.setStartValue(self.right_drawer.pos())
        self.anim_right.setEndValue(target_pos)
        self.anim_right.start()
        
        if open_state:
            self.right_drawer.raise_()
            self.action_dock.raise_()

    def handle_canvas_mouse_move(self, event):
        if hasattr(self, 'about_modal') and self.about_modal.isVisible():
            return
        pos = event.pos()
        sw = self.width()
        sh = self.height()
        if pos.x() <= 24:
            self.set_left_drawer_open(True)
        elif pos.y() <= 24:
            self.set_top_drawer_open(True)
        elif pos.x() >= sw - 24:
            self.set_right_drawer_open(True)

    def dragEnterEvent(self, event):
        self.settings.dragEnterEvent(event)

    def dropEvent(self, event):
        self.settings.dropEvent(event)
        if hasattr(self, 'mode_capsule'):
            self.mode_capsule.set_current_mode(self.clock.clock_style)
        self.restore_apply_button()

    def mouseMoveEvent(self, event):
        self.handle_canvas_mouse_move(event)
        super().mouseMoveEvent(event)

    def handle_canvas_mouse_press(self, event):
        pos = event.pos()
        if hasattr(self, 'about_modal') and self.about_modal.isVisible():
            if not self.about_modal.geometry().contains(pos):
                self.hide_about()
                return
        if self.left_open and not self.left_drawer.geometry().contains(pos):
            self.set_left_drawer_open(False)
        if self.top_open and not self.top_drawer.geometry().contains(pos):
            self.set_top_drawer_open(False)
        if self.right_open and not self.right_drawer.geometry().contains(pos):
            self.set_right_drawer_open(False)

    def mousePressEvent(self, event):
        pos = event.pos()
        if hasattr(self, 'about_modal') and self.about_modal.isVisible():
            if not self.about_modal.geometry().contains(pos):
                if self.btn_info.geometry().contains(pos):
                    super().mousePressEvent(event)
                    return
                self.hide_about()
                event.accept()
                return
        # If click hits floating HUD controls, let children handle it without interruption
        if (self.btn_info.geometry().contains(pos) or 
            self.action_dock.geometry().contains(pos) or 
            self.mode_capsule.geometry().contains(pos)):
            super().mousePressEvent(event)
            return

        if self.left_open and not self.left_drawer.geometry().contains(pos) and not self.left_grabber.geometry().contains(pos):
            self.set_left_drawer_open(False)
        if self.top_open and not self.top_drawer.geometry().contains(pos) and not self.top_grabber.geometry().contains(pos):
            self.set_top_drawer_open(False)
        if self.right_open and not self.right_drawer.geometry().contains(pos) and not self.right_grabber.geometry().contains(pos):
            self.set_right_drawer_open(False)
        super().mousePressEvent(event)

    def toggle_about(self):
        if hasattr(self, 'about_modal') and self.about_modal.isVisible():
            self.hide_about()
        else:
            self.show_about()

    def show_about(self):
        self.set_left_drawer_open(False)
        self.set_top_drawer_open(False)
        self.set_right_drawer_open(False)
        if hasattr(self, 'action_dock'):
            self.action_dock.hide()
        if hasattr(self, 'about_modal'):
            self.about_modal.show_modal()

    def hide_about(self):
        if hasattr(self, 'about_modal') and self.about_modal.isVisible():
            self.about_modal.hide_modal()
        if hasattr(self, 'action_dock'):
            self.action_dock.show()
            self.action_dock.raise_()

    def changeEvent(self, event):
        if event.type() == QEvent.Type.ActivationChange and self.isActiveWindow():
            if hasattr(self, 'clock') and self.clock:
                self.clock.update()
        super().changeEvent(event)

    def apply_clicked(self):
        if not self.settings.save_config():
            return
        self.apply_feedback_timer.stop()
        self.set_apply_saved(True)

    def set_apply_saved(self, saved):
        if not hasattr(self, 'action_dock'):
            return
        btn = self.action_dock.btn_apply
        saved = bool(saved)
        if bool(btn.property('savedState')) == saved and btn.text() == ('Saved' if saved else 'Apply'):
            return
        btn.setProperty('savedState', saved)
        btn._bevel_key = None
        if saved:
            btn.setText("Saved")
            btn.setIcon(action_icon("saved", None))
            btn.setIconSize(QSize(16, 16))
            btn.setStyleSheet("""
                QPushButton {
                    background-color: #18342A;
                    color: #86EFAC;
                    border: 1px solid rgba(110, 231, 183, 0.38);
                    border-radius: 8px;
                    font-weight: 600;
                    font-size: 11.5px;
                    padding: 0px;
                }
            """)
        else:
            btn.setText("Apply")
            btn.setIcon(action_icon("apply", None))
            btn.setIconSize(QSize(16, 16))
            btn.setStyleSheet(f"""
                QPushButton {{
                    background-color: {self.win_accent};
                    color: {self.contrast_text};
                    border: 1px solid rgba(255, 255, 255, 0.20);
                    border-radius: 8px;
                    font-weight: 600;
                    font-size: 11.5px;
                    padding: 0px;
                }}
                QPushButton:hover {{
                    background-color: {self.hover_accent};
                }}
            """)
        btn.update()

    def restore_apply_button(self):
        self.set_apply_saved(False)

    def reset_defaults_clicked(self):
        prev_state = self.settings.reset_state
        self.settings.request_reset()
        if prev_state == 1:
            self.settings.sync_studio_clock()
            self.mode_capsule.set_current_mode(self.clock.clock_style)
            self.restore_apply_button()

    def close_studio(self):
        if not self._closing:
            self.close()

    def closeEvent(self, event):
        if self._closing:
            event.accept()
            return
        self._closing = True
        QApplication.instance().removeEventFilter(self)
        self.backdrop_refresh.stop()
        self.apply_feedback_timer.stop()
        for animation in (self.anim_left, self.anim_top, self.anim_right):
            animation.stop()
        self.clock.anim_timer.stop()
        self.clock.sync_timer.stop()
        if self.mode_capsule._anim_group is not None:
            self.mode_capsule._anim_group.stop()
        self.setUpdatesEnabled(False)
        self.hide()
        self.settings.restore_cards()
        self.settings.studio = None
        self.settings.show()
        self.settings.raise_()
        self.settings.activateWindow()
        self.settings.btn_fullscreen.setFocus()
        event.accept()

    def keyPressEvent(self, event):
        if hasattr(self, 'about_modal') and self.about_modal.isVisible():
            if event.key() in (Qt.Key.Key_Escape, Qt.Key.Key_Return, Qt.Key.Key_Space):
                self.hide_about()
            event.accept()
            return
        if event.key() in (Qt.Key.Key_Up, Qt.Key.Key_Down) and not self.about_modal.isVisible():
            step = 1 if event.key() == Qt.Key.Key_Up else -1
            self.settings.set_mode((self.clock.clock_style + step) % len(MODE_NAMES))
            event.accept()
            return
        if event.key() == Qt.Key.Key_Space:
            if not event.isAutoRepeat():
                self.settings.preview.toggle_ambient()
            event.accept()
            return
        elif event.key() in (Qt.Key.Key_Escape, Qt.Key.Key_F11):
            if self.left_open or self.top_open or self.right_open:
                self.set_left_drawer_open(False)
                self.set_top_drawer_open(False)
                self.set_right_drawer_open(False)
                event.accept()
                return
            self.close_studio()
            event.accept()
            return
        elif event.key() == Qt.Key.Key_Z and (event.modifiers() & Qt.KeyboardModifier.ControlModifier):
            self.close_studio()
            event.accept()
            return
        super().keyPressEvent(event)


class ZigzagDivider(QWidget):
    def __init__(self, vertical_padding=0, straight=False):
        super().__init__()
        self._straight = straight
        self.setFixedHeight((2 if straight else 9) + 2 * vertical_padding)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)

    def paintEvent(self, event):
        span = self.width() - 2
        if span <= 0:
            return
        middle = self.height() / 2
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        pen = QPen(QColor(153, 165, 179, 96), 1.6)
        pen.setCapStyle(Qt.PenCapStyle.RoundCap)
        pen.setJoinStyle(Qt.PenJoinStyle.RoundJoin)
        if self._straight:
            painter.setPen(pen)
            painter.drawLine(QPointF(1, middle), QPointF(1 + span, middle))
            return
        # Fit complete teeth across the card so both ends align with the controls.
        steps = max(2, 2 * round(span / 9))
        path = QPainterPath(QPointF(1, middle - 1.5))
        for step in range(1, steps + 1):
            path.lineTo(1 + span * step / steps, middle + (1.5 if step % 2 else -1.5))
        painter.strokePath(path, pen)


def paint_speed_pill(widget, fill, outline, opacity=1.0):
    painter = QPainter(widget)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing)
    if opacity < 1.0:
        painter.setOpacity(opacity)
    bounds = QRectF(widget.rect()).adjusted(0.5, 0.5, -0.5, -0.5)
    painter.setBrush(fill)
    painter.setPen(QPen(outline, 1))
    painter.drawRoundedRect(bounds, bounds.height() / 2, bounds.height() / 2)


class OrbSpeedHighlight(QWidget):
    def paintEvent(self, event):
        parent = self.parentWidget()
        opacity = getattr(parent, "_disabled_alpha", 1.0 if self.isEnabled() else 0.38)
        paint_speed_pill(self, QColor(210, 218, 228, 31), QColor(173, 192, 214, 115), opacity)


class OrbSpeedCapsule(QFrame):
    def __init__(self):
        super().__init__()
        self.group = QButtonGroup(self)
        self.highlight = OrbSpeedHighlight(self)
        self.highlight.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)
        self.highlight.hide()
        self.glide = QPropertyAnimation(self.highlight, b"geometry", self)
        self.glide.setDuration(240)
        self.glide.setEasingCurve(QEasingCurve.Type.InOutCubic)
        self.group.buttonClicked.connect(lambda _: self.sync_highlight(animate=True))
        self._disabled_alpha = 1.0
        self._enable_anim = QVariantAnimation(self)
        self._enable_anim.setDuration(160)
        self._enable_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._enable_anim.valueChanged.connect(self._on_enable_alpha)

    def _on_enable_alpha(self, value):
        self._disabled_alpha = float(value)
        self.update()
        self.highlight.update()

    def changeEvent(self, event):
        super().changeEvent(event)
        if event.type() == QEvent.Type.EnabledChange:
            target = 1.0 if self.isEnabled() else 0.38
            cursor = Qt.CursorShape.PointingHandCursor if self.isEnabled() else Qt.CursorShape.ArrowCursor
            for btn in self.group.buttons():
                btn.setCursor(cursor)
            self._enable_anim.stop()
            if self.isVisible() and self._disabled_alpha != target:
                self._enable_anim.setStartValue(self._disabled_alpha)
                self._enable_anim.setEndValue(target)
                self._enable_anim.start()
            else:
                self._on_enable_alpha(target)

    def paintEvent(self, event):
        paint_speed_pill(self, QColor(255, 255, 255, 9), QColor(255, 255, 255, 41), self._disabled_alpha)

    def sync_highlight(self, animate=False):
        selected = self.group.checkedButton()
        if selected is None or not self.isVisible():
            return
        self.glide.stop()
        target = selected.geometry()
        if animate and self.highlight.isVisible() and self.highlight.geometry() != target:
            self.glide.setStartValue(self.highlight.geometry())
            self.glide.setEndValue(target)
            self.glide.start()
        else:
            self.highlight.setGeometry(target)
            self.highlight.show()

    def showEvent(self, event):
        super().showEvent(event)
        self.sync_highlight()

    def resizeEvent(self, event):
        super().resizeEvent(event)
        self.sync_highlight()


class OrbChangeReveal(QWidget):
    height_changed = pyqtSignal()

    def __init__(self, top_gap):
        super().__init__()
        self.top_gap = top_gap
        self.row = QWidget(self)
        self.expanded = False
        self._row_height = 0
        self._start = 0.0
        self._target = 0.0
        self._started = 0.0
        self._frame = 0
        self._period = 1 / 60
        self._duration = 0.220
        self._curve = QEasingCurve(QEasingCurve.Type.OutCubic)
        self._running = False
        self._timer = QTimer(self)
        self._timer.setSingleShot(True)
        self._timer.setTimerType(Qt.TimerType.PreciseTimer)
        self._timer.timeout.connect(self._tick)
        self.setFixedHeight(0)

    def _measure_row(self):
        w = self.width()
        if w > 0 and self.row.hasHeightForWidth():
            hint_h = self.row.heightForWidth(w)
        else:
            hint_h = self.row.sizeHint().height()
        if hint_h > 0:
            self._row_height = hint_h
        return self._row_height

    def resizeEvent(self, event):
        super().resizeEvent(event)
        row_height = self._measure_row()
        self.row.setGeometry(0, self.height() - row_height, self.width(), row_height)

    def _repaint_owner(self):
        parent = self.parentWidget()
        if parent is None:
            return
        parent.update()
        win = parent.window()
        if win is not None and win is not parent:
            origin = parent.mapTo(win, QPoint(0, 0))
            win.update(QRect(origin, parent.size()).adjusted(-4, -4, 4, 4))

    def _apply_height(self, height):
        h = int(round(height))
        if h == self.height():
            return
        self.row.setVisible(h > 0)
        self.setFixedHeight(h)
        row_height = self._measure_row()
        self.row.setGeometry(0, h - row_height, self.width(), row_height)
        self._repaint_owner()
        self.height_changed.emit()
        if not self.expanded:
            QTimer.singleShot(0, self._repaint_owner)

    def _tick(self):
        if not self._running:
            return
        elapsed = time.perf_counter() - self._started
        progress = min(1.0, elapsed / self._duration)
        eased = self._curve.valueForProgress(progress)
        self._apply_height(self._start + (self._target - self._start) * eased)
        if progress >= 1.0:
            self._running = False
            self._repaint_owner()
            QTimer.singleShot(0, self._repaint_owner)
            return
        self._frame = max(self._frame + 1, int(elapsed / self._period) + 1)
        remaining = self._started + self._frame * self._period - time.perf_counter()
        self._timer.start(max(1, round(remaining * 1000)))

    def set_expanded(self, expanded):
        if expanded == self.expanded:
            return False
        self.expanded = expanded
        self.row.setEnabled(expanded)
        self._timer.stop()
        self._running = False
        target = float(self._measure_row() + self.top_gap) if expanded else 0.0
        start = float(self.height())
        if self.isVisible() and start != target:
            hz = self.screen().refreshRate() if self.screen() else 60
            self._period = 1.0 / max(60.0, min(360.0, hz or 60.0))
            self._start = start
            self._target = target
            self._started = time.perf_counter()
            self._frame = 0
            self._running = True
            self._tick()
        else:
            self._apply_height(target)
            QTimer.singleShot(0, self._repaint_owner)
        return True


class OrbMotionPreview(QWidget):
    def __init__(self, clock):
        super().__init__()
        self.setFixedSize(102, 16)
        self.clock = clock
        self.speed = 1.0
        self.phase = 0.0
        self.last_tick = 0.0
        self.timer = QTimer(self)
        self.timer.setInterval(33)
        self.timer.timeout.connect(self.advance)

    def advance(self):
        now = time.monotonic()
        self.phase = (self.phase + min(0.1, now - self.last_tick) * self.speed) % 2.4
        self.last_tick = now
        self.update()

    def showEvent(self, event):
        super().showEvent(event)
        self.last_tick = time.monotonic()
        self.timer.start()

    def hideEvent(self, event):
        self.timer.stop()
        super().hideEvent(event)

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        center = QPointF(self.width() / 2, self.height() / 2)
        painter.setPen(Qt.PenStyle.NoPen)
        self.clock.update_orb_colors()
        for index, color in enumerate(self.clock.orb_colors):
            wave = math.sin(math.tau * (self.phase / 2.4 - index / 3))
            painter.setOpacity(0.83 + 0.17 * wave)
            painter.setBrush(color)
            painter.drawRoundedRect(
                QRectF(center.x() - 50 + 36 * index, center.y() - 4, 28, 8), 4, 4
            )


class ModeSettingsPages(QStackedWidget):
    height_changed = pyqtSignal()

    def event(self, event):
        handled = super().event(event)
        if event.type() == QEvent.Type.LayoutRequest:
            self.fit_mode()
        return handled

    def fit_mode(self, animate=False):
        if self.count() != len(MODE_NAMES):
            return
        current = self.currentIndex()
        # Flip and Dino share space under the scale row. Measure the other pages individually.
        pages = (current,) if current in (1, AMBIENT_ONLY) else (0, 2)
        for i in pages:
            self.widget(i).ensurePolished()
        frame = self.contentsMargins()
        height = frame.top() + frame.bottom() + max(
            max(self.widget(i).sizeHint().height(), self.widget(i).minimumSizeHint().height())
            for i in pages
        )
        if self.minimumHeight() != height or self.maximumHeight() != height:
            self.setFixedHeight(height)
            self.height_changed.emit()


class SettingsDialog(QDialog):
    def __init__(self, config_path):
        super().__init__()
        launch_screen = QApplication.screenAt(QCursor.pos())
        if launch_screen is not None:
            self.setScreen(launch_screen)
        self._center_on_first_show = True
        load_ui_font()
        self.setWindowTitle("Dinoscreener Settings")
        self.resize(680, 1)
        self.setAcceptDrops(True)
        
        # Subpixel ClearType Antialiased Font Hierarchy
        ui_font = QFont(["Google Sans Flex", "Segoe UI Emoji", "Arial", "sans-serif"])
        ui_font.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
        ui_font.setHintingPreference(QFont.HintingPreference.PreferNoHinting)
        self.setFont(ui_font)
        
        # Load Application Icon
        logo_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "app_icon.png")
        if getattr(sys, 'frozen', False):
            logo_path = os.path.join(sys._MEIPASS, "app_icon.png")
        if os.path.exists(logo_path):
            self.setWindowIcon(QIcon(os.path.join(os.path.dirname(logo_path), "app_icon_taskbar.png")))
        self.logo_path = logo_path
        
        # Windows 11 DWM Mica / Glass Blur Backdrop Setup
        self.is_dwm_active = apply_windows_dwm_effects(self)
        QTimer.singleShot(0, lambda: apply_windows_dwm_effects(self))

        self.win_accent = "#D0D0D0"
        self.contrast_text, self.hover_accent, self.press_accent = get_color_variants(self.win_accent)
        check_icon_path = get_or_create_check_icon(self.contrast_text)
        chevron_icon_path = get_or_create_chevron_icon()

        bg_dialog = "rgba(18, 18, 18, 0.34)" if self.is_dwm_active else "#121212"
        bg_card = "rgba(26, 26, 26, 0.50)" if self.is_dwm_active else "#1A1A1A"

        # Spatial Studio Modern Glass Stylesheet (DWM Mica / Glass Blur with clean solid fallback)
        self.setObjectName('settingsRoot')
        self.setStyleSheet(f"""
            QToolTip {{ background: #292929; color: #F2F2F2; border: 1px solid #606060; padding: 7px; font: 11px "Google Sans Flex"; }}
            QDialog {{
                background-color: {bg_dialog};
            }}
            QLabel {{
                background: transparent;
                color: #FFFFFF;
                font-family: 'Google Sans Flex', 'Google Sans Flex', -apple-system, sans-serif;
            }}
            QFrame {{
                background: transparent;
            }}
            QFrame#bentoCard {{
                background: {bg_card};
                border: 1px solid rgba(255, 255, 255, 0.14);
                border-radius: 14px;
            }}
            QFrame#previewCard {{
                background: #000000;
                border: none;
                border-radius: 12px;
            }}
            /* Fluent Checkbox with Windows Accent Color & Rounded Indicator */
            QCheckBox {{
                color: #D2D2D2;
                font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
                font-size: 11.5px;
                spacing: 8px;
                background: transparent;
            }}
            QCheckBox:focus {{ color: #FFFFFF; }}
            QCheckBox::indicator:focus {{ border: 2px solid #FFFFFF; }}
            QCheckBox:hover {{
                color: #FFFFFF;
            }}
            QCheckBox::indicator {{
                width: 17px;
                height: 17px;
                border: 1px solid rgba(255, 255, 255, 0.22);
                border-radius: 6px;
                background: rgba(255, 255, 255, 0.05);
            }}
            QCheckBox::indicator:hover {{
                border-color: rgba(255, 255, 255, 0.45);
                background: rgba(255, 255, 255, 0.09);
            }}
            QCheckBox::indicator:checked {{
                background-color: {self.win_accent};
                border-color: {self.win_accent};
                border-radius: 6px;
                image: url("{check_icon_path}");
            }}
            /* Tactile Modern Slider with Windows Accent */
            QSlider {{
                min-height: 24px;
                background: transparent;
            }}
            QSlider::groove:horizontal {{
                height: 6px;
                background: rgba(255, 255, 255, 0.12);
                border-radius: 3px;
            }}
            QSlider::sub-page:horizontal {{
                background: {self.win_accent};
                border-radius: 3px;
            }}
            QSlider::handle:horizontal {{
                background: #FFFFFF;
                border: 2px solid {self.win_accent};
                width: 18px;
                height: 18px;
                margin: -6px 0;
                border-radius: 9px;
            }}
            QSlider::handle:horizontal:hover {{
                background: #FFFFFF;
                border: 2px solid #FFFFFF;
                width: 18px;
                height: 18px;
                margin: -6px 0;
                border-radius: 9px;
            }}
            /* Comboboxes - Smooth Rounded Pill Style with Visible Chevron Arrow */
            QComboBox, QFontComboBox {{
                background: rgba(255, 255, 255, 0.06);
                color: #FFFFFF;
                border: 1px solid rgba(255, 255, 255, 0.14);
                border-radius: 12px;
                padding: 4px 10px;
                font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
                font-size: 11px;
                min-height: 20px;
            }}
            QComboBox:hover, QFontComboBox:hover {{
                background: rgba(255, 255, 255, 0.10);
                border-color: rgba(255, 255, 255, 0.28);
            }}
            QComboBox::drop-down, QFontComboBox::drop-down {{
                subcontrol-origin: padding;
                subcontrol-position: top right;
                width: 22px;
                border: none;
            }}
            QComboBox::down-arrow, QFontComboBox::down-arrow {{
                image: url("{chevron_icon_path}");
                width: 10px;
                height: 10px;
            }}
            QComboBox QAbstractItemView, QFontComboBox QAbstractItemView {{
                background: #242424;
                color: #FFFFFF;
                selection-background-color: {self.win_accent};
                selection-color: {self.contrast_text};
                border: 1px solid rgba(255, 255, 255, 0.15);
                border-radius: 10px;
                padding: 4px;
            }}
        """)
        
        self.config_path = config_path
        self.config = self.load_config()
        self.custom_chime_path = self.config.get("custom_chime_path", "")
        
        saved_prim = self.config.get("primary_font", "")
        self.saved_primary_font = saved_prim if (saved_prim and os.path.exists(saved_prim)) else ""
        self.saved_dino_font = self.config.get("dino_font", "Bungee")
        
        saved_char = self.config.get("custom_character_image", "")
        self.saved_char_image = saved_char if (saved_char and os.path.exists(saved_char)) else ""
        self.saved_char_type = self.config.get("character_type", "dino").capitalize()
        if self.saved_char_type not in ["Dino", "Custom"]:
            self.saved_char_type = "Dino"
        if self.saved_char_type == "Custom" and not self.saved_char_image:
            self.saved_char_type = "Dino"
            
        load_clock_font()

        self.latest_update_info = None
        self.initUI()
        self.reset_state = 0
        self.reset_dismiss_filter = ResetDismissFilter(self)
        QApplication.instance().installEventFilter(self.reset_dismiss_filter)
        for switch in self.findChildren(VectorCheckBox):
            switch.toggled.connect(lambda checked: self.set_reset_state(0))
        polish_controls(self, self.win_accent)
        self.pages.fit_mode()
        self.layout().activate()
        desired = self.size().expandedTo(self.layout().minimumSize())
        screen = self.screen().availableGeometry()
        if desired.height() > screen.height()-80 or desired.width() > screen.width()-40:
            content = QWidget()
            content.setObjectName('settingsContent')
            content.setStyleSheet('QWidget#settingsContent { background: transparent; }')
            content.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
            content.setLayout(self.layout())
            content.setMinimumSize(desired)
            self.settings_scroll = QScrollArea(self)
            self.settings_scroll.setWidgetResizable(True)
            self.settings_scroll.setFrameShape(QFrame.Shape.NoFrame)
            self.settings_scroll.setStyleSheet('QScrollArea { background: transparent; border: none; }')
            self.settings_scroll.viewport().setAutoFillBackground(False)
            self.settings_scroll.viewport().setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
            self.settings_scroll.setWidget(content)
            outer = QVBoxLayout(self)
            outer.setContentsMargins(0,0,0,0)
            outer.addWidget(self.settings_scroll)
            self.setFixedSize(min(desired.width()+18, max(400, screen.width()-40)), min(desired.height()+18, max(400, screen.height()-80)))
        else:
            self.setFixedSize(desired)
        self.installEventFilter(self)
        self.setFocus(Qt.FocusReason.OtherFocusReason)
        self.check_font_changed()
        self.check_char_changed()
        
        # Start background update check
        self.bg_update_worker = UpdateCheckerWorker(self)
        self.bg_update_worker.update_result.connect(self.on_bg_update_checked)
        self.bg_update_worker.start()
        
    def dragEnterEvent(self, event):
        if event.mimeData().hasUrls():
            for u in event.mimeData().urls():
                ext = os.path.splitext(u.toLocalFile())[1].lower()
                if ext in ['.ttf', '.otf', '.png', '.jpg', '.jpeg', '.bmp', '.webp', '.wav', '.mp3', '.ogg', '.flac']:
                    event.acceptProposedAction()
                    return
        event.ignore()

    def dropEvent(self, event):
        if event.mimeData().hasUrls():
            for u in event.mimeData().urls():
                path = u.toLocalFile()
                ext = os.path.splitext(path)[1].lower()
                if ext in ['.ttf', '.otf']:
                    self.handle_font_import(path)
                    self.set_mode(2)
                    event.acceptProposedAction()
                    return
                elif ext in ['.png', '.jpg', '.jpeg', '.bmp', '.webp']:
                    self.handle_character_import(path)
                    self.set_mode(2)
                    event.acceptProposedAction()
                    return
                elif ext in ['.wav', '.mp3', '.ogg', '.flac']:
                    self.handle_sound_import(path)
                    self.set_mode(0)
                    event.acceptProposedAction()
                    return

    def showEvent(self, event):
        super().showEvent(event)
        if not hasattr(self, 'settings_scroll'):
            self.layout().activate()
            self.setFixedSize(self.size().expandedTo(self.layout().minimumSize()))

        if self._center_on_first_show:
            self._center_on_first_show = False
            area = self.screen().availableGeometry()
            frame = self.frameGeometry()
            frame.moveCenter(area.center())
            self.move(max(area.left(), frame.left()), max(area.top(), frame.top()))

    def eventFilter(self, obj, event):
        if event.type() == event.Type.KeyPress:
            if event.key() == Qt.Key.Key_Space:
                if hasattr(self, 'ambient_cb'):
                    if not event.isAutoRepeat():
                        self.preview.toggle_ambient()
                    return True
            elif event.key() == Qt.Key.Key_Up or event.key() == Qt.Key.Key_Down:
                new_style = (self.preview.clock_style + (1 if event.key() == Qt.Key.Key_Up else -1)) % len(MODE_NAMES)
                self.set_mode(new_style)
                return True
            elif event.key() in (Qt.Key.Key_Plus, Qt.Key.Key_Equal):
                self.step_scale(5)
                return True
            elif event.key() in (Qt.Key.Key_Minus, Qt.Key.Key_Underscore):
                self.step_scale(-5)
                return True
        return super().eventFilter(obj, event)

    def get_default_config(self):
        return {
            "accent_color": get_windows_accent_color(),
            "show_info": True,
            "show_weather": True,
            "show_battery": True,
            "use_fahrenheit": False,
            "ambient_mode": False,
            "flip_ambient_lock": True,
            "flip_ambient_mode": True,
            "strict_exit": False,
            "enable_win_key": False,
            "brightness": 100,
            "clock_style": 2,
            "last_clock_style": 2,
            "clock_scales": {"0": 0.45, "1": 0.45, "2": 0.45},
            "use_24hr": False,
            "leading_zero": False,
            "leading_zeros": {"0": False, "1": True, "2": False},
            "live_weather": False,
            "pixel_shift": False,
            "hourly_chime": False,
            "chime_preset": "acoustic_bell",
            "chime_volume": 45,
            "custom_chime_path": "",
            "primary_font": "",
            "ignore_media_keys": False,
            "dino_font": "Bungee",
            "character_type": "dino",
            "custom_character_image": "",
            "orb_palette": "Deep Blue",
            "orb_speed": "Gentle",
            "orb_change_speed": "Gentle",
            "orb_custom": "#7467dd",
            "last_update_check": 0.0,
            "last_notified_tag": "",
            "update_etag": "",
        }

    def load_config(self):
        default_config = self.get_default_config()
        if os.path.exists(self.config_path):
            try:
                with open(self.config_path, 'r', encoding='utf-8') as f:
                    loaded = json.load(f)
                if isinstance(loaded, dict):
                    if loaded.get("accent_color") in ["#0078D4", "#8F96BF", "#A5A9DE", "#a5a9de", "#D0D0D0", get_windows_accent_color(), None]:
                        loaded["accent_color"] = get_windows_accent_color()
                    if "show_weather" not in loaded and isinstance(loaded.get("show_info"), bool):
                        loaded["show_weather"] = loaded["show_info"]
                    if "show_battery" not in loaded and isinstance(loaded.get("show_info"), bool):
                        loaded["show_battery"] = loaded["show_info"]
                    if "use_fahrenheit" not in loaded and isinstance(loaded.get("live_weather"), bool):
                        loaded["use_fahrenheit"] = loaded["live_weather"]
                    if "leading_zero" in loaded and "leading_zeros" not in loaded:
                        loaded["leading_zeros"] = loaded["leading_zero"]
                    default_config = sanitize_desktop_config(default_config, loaded)
            except Exception:
                pass
        return default_config

    def save_config(self):
        fields = list(self.findChildren(PercentageField))
        if getattr(self, "studio", None) is not None:
            fields.extend(self.studio.findChildren(PercentageField))
        for field in fields:
            if field.hasFocus():
                field.commit()
                field.clearFocus()
        if hasattr(self, "idle_delay"):
            try:
                linux_idle.configure(self.idle_delay.currentData())
            except (OSError, ValueError, RuntimeError, subprocess.TimeoutExpired) as exc:
                self.idle_status.setText(f"Couldn’t apply the idle timer. {exc}")
                self.idle_status.show()
                return False
        self.config["show_weather"] = self.show_weather_cb.isChecked()
        self.config["show_battery"] = self.show_battery_cb.isChecked()
        self.config["use_fahrenheit"] = self.fahrenheit_cb.isChecked()
        self.config["show_info"] = self.show_weather_cb.isChecked() or self.show_battery_cb.isChecked()
        self.config["ambient_mode"] = self.preview.ambient_preference
        self.config["flip_ambient_lock"] = self.preview.flip_ambient_lock
        self.config["flip_ambient_mode"] = self.preview.flip_ambient_mode
        self.config["strict_exit"] = self.strict_cb.isChecked()
        self.config["enable_win_key"] = self.win_cb.isChecked()
        self.config["brightness"] = self.bright_slider.value()
        self.config["clock_style"] = self.preview.clock_style
        self.config["last_clock_style"] = self.preview.last_clock_style
        self.config["clock_scales"] = self.preview.clock_scales
        self.config["use_24hr"] = self.use_24hr_cb.isChecked()
        self.config["leading_zeros"] = self.preview.leading_zeros
        self.config["pixel_shift"] = self.pixel_shift_cb.isChecked()
        self.config["hourly_chime"] = self.hourly_chime_cb.isChecked()
        self.config["chime_preset"] = self.chime_sound_cb.currentData() if hasattr(self, 'chime_sound_cb') else "acoustic_bell"
        self.config["chime_volume"] = self.chime_vol_slider.value() if hasattr(self, 'chime_vol_slider') else 45
        self.config["custom_chime_path"] = getattr(self, "custom_chime_path", "")
        self.config["primary_font"] = getattr(self, 'primary_font', "")
        self.config["ignore_media_keys"] = self.media_key_preference
        self.config["dino_font"] = getattr(self.preview, 'dino_font', "Bungee")
        self.config["character_type"] = getattr(self.preview, 'character_type', "dino")
        self.config["custom_character_image"] = getattr(self, 'custom_character_image', "")

        write_json_atomic(self.config_path, self.config, indent=4)
        return True

    def _prepare_exit(self):
        if hasattr(self, 'studio') and self.studio:
            try:
                self.studio.close()
            except Exception:
                pass
        if hasattr(self, 'preview'):
            self.preview.anim_timer.stop()
            self.preview.sync_timer.stop()
        app = QApplication.instance()
        if app is not None and hasattr(self, 'reset_dismiss_filter'):
            app.removeEventFilter(self.reset_dismiss_filter)

    def save_settings(self):
        if not self.save_config():
            return
        self._prepare_exit()
        self.accept()
        QApplication.quit()

    def closeEvent(self, event):
        self._prepare_exit()
        QApplication.quit()
        super().closeEvent(event)

    def reject(self):
        self._prepare_exit()
        QApplication.quit()
        super().reject()

    def restore_cards(self):
        if not hasattr(self, 'cards_row'):return
        owner = self.cards_row.parentWidget()
        owner.setUpdatesEnabled(False)
        try:
            for index,card in enumerate((self.card_mode,self.card_disp,self.card_sys)):
                # Explicitly release scroll ownership before reparenting; layout
                # membership alone does not guarantee a valid on-screen geometry.
                parent = card.parentWidget()
                if parent and isinstance(parent.parentWidget(),QScrollArea):
                    parent.parentWidget().takeWidget()
                self.cards_row.removeWidget(card)
                card.hide();card.setParent(owner)
                self.cards_row.insertWidget(index,card,stretch=1)
                card.show();card.updateGeometry()
            self.cards_row.invalidate()
            owner.layout().invalidate()
            owner.layout().activate()
        finally:
            owner.setUpdatesEnabled(True)
            owner.update()
        self.preview.last_frame_time = time.perf_counter()
        self.preview.checkTime()
        self.preview.anim_timer.start(self.preview.target_frame_interval)
        self.preview.sync_timer.start(200)

    def update_strict_exit(self, state=None):
        self.preview.strict_exit = self.strict_cb.isChecked()
        self.sync_media_switch()
        self.sync_studio_clock()

    def sync_media_switch(self):
        locked = self.strict_cb.isChecked()
        self.ignore_media_cb.blockSignals(True)
        self.ignore_media_cb.setChecked(locked or self.media_key_preference)
        self.ignore_media_cb.blockSignals(False)
        self.ignore_media_cb.setEnabled(not locked)
        self.ignore_media_cb.setAttribute(Qt.WidgetAttribute.WA_AlwaysShowToolTips, True)
        self.ignore_media_cb.setToolTip("Lock on exit is on. Volume and track keys cannot dismiss the screensaver." if locked
                                       else "Volume and track keys won't close the screensaver.")
        self.preview.ignore_media_keys = self.ignore_media_cb.isChecked()

    def update_ignore_media(self, state=None):
        self.media_key_preference = self.ignore_media_cb.isChecked()
        self.preview.ignore_media_keys = self.ignore_media_cb.isChecked()
        self.sync_studio_clock()

    def update_enable_win_key(self, state=None):
        self.preview.enable_win_key = self.win_cb.isChecked()
        self.sync_studio_clock()

    def _get_active_dialog_parent(self):
        try:
            if hasattr(self, 'studio') and self.studio and self.studio.isVisible():
                return self.studio
        except (RuntimeError, AttributeError):
            self.studio = None
        except Exception:
            pass
        return self

    def sync_studio_clock(self):
        try:
            if hasattr(self, 'studio') and self.studio:
                if not self.studio.isVisible():
                    return
                c = getattr(self.studio, 'clock', None)
                if not c:
                    return
                p = self.preview
                mode_changed = c.clock_style != p.clock_style
                c.select_style(p.clock_style)
                c.last_clock_style = p.last_clock_style
                c.set_orbs(self.config, p.rotary_accent)
                if mode_changed:
                    self.studio.mode_capsule.set_current_mode(c.clock_style)
                    c.last_frame_time = time.perf_counter()
                    c._next_frame_due = c.last_frame_time
                c.clock_scales = dict(p.clock_scales)
                c.leading_zeros = dict(p.leading_zeros)
                c.rotary_accent = p.rotary_accent
                c.ambient_preference = p.ambient_preference
                c.flip_ambient_lock = p.flip_ambient_lock
                c.flip_ambient_mode = p.flip_ambient_mode
                c.brightness = p.brightness
                c.use_24hr = p.use_24hr
                c.show_weather = p.show_weather
                c.show_battery = p.show_battery
                c.use_fahrenheit = p.use_fahrenheit
                c.pixel_shift = p.pixel_shift
                c.strict_exit = getattr(p, 'strict_exit', False)
                c.ignore_media_keys = getattr(p, 'ignore_media_keys', False)
                c.enable_win_key = getattr(p, 'enable_win_key', False)
                c.hourly_chime = p.hourly_chime
                c.chime_preset = getattr(p, 'chime_preset', 'acoustic_bell')
                c.chime_volume = getattr(p, 'chime_volume', 45)
                c.custom_chime_path = getattr(p, 'custom_chime_path', '')
                c.primary_font = getattr(p, 'primary_font', '')
                c.primary_font_family = getattr(p, 'primary_font_family', '')
                c.dino_font = getattr(p, 'dino_font', 'Bungee')
                c.character_type = getattr(p, 'character_type', 'dino')
                c.custom_character_image = getattr(p, 'custom_character_image', '')
                if hasattr(p, 'custom_char_pixmap') and p.custom_char_pixmap and not p.custom_char_pixmap.isNull():
                    # QPixmap sharing avoids reopening the sprite on every slider tick.
                    c.custom_char_pixmap = p.custom_char_pixmap
                elif c.character_type == "custom" and c.custom_character_image and c.custom_char_pixmap.isNull():
                    c.set_custom_character(c.custom_character_image)
                if c.anim_timer.interval() != c.target_frame_interval:
                    c.anim_timer.setInterval(c.target_frame_interval)
                c.update()
                self.studio.restore_apply_button()
                self.studio.backdrop_refresh.start(80)
        except (RuntimeError, AttributeError):
            self.studio = None
        except Exception:
            pass

    def test_fullscreen(self):
        try:
            self.studio = FullscreenStudioMode(self)
            if self.screen() is not None:
                self.studio.setScreen(self.screen())
            self.preview.anim_timer.stop()
            self.preview.sync_timer.stop()
            self.hide()
            self.set_reset_state(self.reset_state)
            self.studio.showFullScreen()
            self.studio.raise_()
            self.studio.activateWindow()
            if sys.platform == "win32":
                try:
                    import ctypes
                    ctypes.windll.user32.SetForegroundWindow(int(self.studio.winId()))
                except Exception:
                    pass
        except Exception as e:
            self.show()
            import traceback
            traceback.print_exc()
            print("Error launching fullscreen studio mode:", e)

    def set_reset_state(self, state):
        self.reset_state = state
        buttons = [self.reset_button]
        studio = getattr(self, 'studio', None)
        if studio and hasattr(studio, 'action_dock'):
            buttons.append(studio.action_dock.btn_reset)
        for button in buttons:
            button.setText(('Reset Defaults','Are you Sure?','Resetted!')[state])
            button.setProperty('resetState', state)
            button._bevel_key = None
            button.update()

    def open_windows_screensaver_setup(self):
        if sys.platform != "win32":
            return
        candidates = []
        if getattr(sys, "frozen", False):
            if sys.executable.lower().endswith(".scr"):
                candidates.append(sys.executable)
            candidates.append(os.path.join(os.path.dirname(sys.executable), "Dinoscreener.scr"))
        else:
            base = os.path.dirname(os.path.abspath(__file__))
            candidates.extend([
                os.path.join(base, "Dinoscreener.scr"),
                os.path.join(base, "dist", "Dinoscreener.scr"),
            ])
        scr_path = next((p for p in candidates if p and os.path.exists(p)), None)
        try:
            if scr_path:
                subprocess.Popen(["rundll32.exe", "desk.cpl,InstallScreenSaver", scr_path])
            else:
                subprocess.Popen(["control.exe", "desk.cpl,,@screensaver"])
        except OSError:
            pass

    def request_reset(self):
        if self.reset_state == 0:
            self.set_reset_state(1)
        elif self.reset_state == 1:
            self.reset_defaults()
            self.set_reset_state(2)

    def reset_defaults(self):
        # Reset UI controls and in-memory stage preview to factory defaults.
        # CRITICAL: self.config_path on disk is NOT modified until the user explicitly clicks 'Apply'!
        update_meta = {
            k: self.config[k]
            for k in ("last_update_check", "last_notified_tag", "update_etag")
            if k in self.config
        }
        self.config = self.get_default_config()
        self.config.update(update_meta)
        default_style = self.config.get("clock_style", 2)
        if hasattr(self, "idle_delay"):
            self.idle_delay.setCurrentIndex(0)
        self.preview.clock_scales = dict(self.config["clock_scales"])
        self.preview.leading_zeros = dict(self.config["leading_zeros"])
        self.scale_slider.setValue(int(self.preview.clock_scales.get(str(default_style), 0.45) * 100))
        self.bright_slider.setValue(100)
        self.use_24hr_cb.setChecked(False)
        self.leading_zero_cb.setChecked(self.preview.leading_zeros[str(default_style)])
        self.preview.flip_ambient_mode = True
        self.preview.ambient_preference = False
        self.flip_lock_cb.setChecked(True)
        self.refresh_ambient_controls()
        self.strict_cb.setChecked(False)
        self.ignore_media_cb.setChecked(False)
        self.win_cb.setChecked(False)
        self.pixel_shift_cb.setChecked(False)
        self.hourly_chime_cb.setChecked(False)
        self.custom_chime_path = ""
        self.preview.custom_chime_path = ""
        self.preview.chime_preset = self.config.get("chime_preset", "acoustic_bell")
        self.preview.chime_volume = self.config.get("chime_volume", 45)
        if hasattr(self, 'chime_vol_slider'):
            self.chime_vol_slider.setValue(45)
        self.refresh_chime_combobox()
        self.show_weather_cb.setChecked(True)
        self.show_battery_cb.setChecked(True)
        self.fahrenheit_cb.setChecked(False)
        self.primary_font = ""
        self.preview.primary_font = ""
        self.preview.primary_font_family = "" if sys.platform.startswith("linux") else "Google Sans"
        self.preview.dino_font = "Bungee"
        self.refresh_font_combobox()
        self.check_font_changed()
        self.custom_character_image = ""
        self.preview.character_type = "dino"
        self.preview.set_custom_character("")
        self.refresh_char_combobox()
        self.check_char_changed()
        self.set_accent_color(get_windows_accent_color())
        self.refresh_orb_settings()
        self.set_mode(default_style)

    def on_preview_scale_scrolled(self, val):
        if hasattr(self, 'scale_slider'):
            self.scale_slider.blockSignals(True)
            self.scale_slider.setValue(val)
            self.scale_slider.blockSignals(False)
            self.lbl_scale_pct.setText(f"{val}%")

    def initUI(self):
        root_layout = QVBoxLayout(self)
        root_layout.setContentsMargins(20, 16, 20, 16)
        root_layout.setSpacing(10)
        
        # 1. TOP HEADER (App Branding with Logo on the left)
        header_row = QHBoxLayout()
        header_row.setContentsMargins(0, 0, 0, 0)
        header_row.setSpacing(10)
        
        lbl_logo = AboutLogoButton()
        lbl_logo.setFixedSize(38, 38)
        lbl_logo.setIconSize(lbl_logo.size())
        lbl_logo.setStyleSheet("background: transparent; border: none; padding: 0px;")
        if hasattr(self, 'logo_path') and os.path.exists(self.logo_path):
            lbl_logo.setIcon(QIcon(get_rounded_pixmap(self.logo_path, size=38, radius=9, dpr=lbl_logo.devicePixelRatioF())))
        header_row.addWidget(lbl_logo, alignment=Qt.AlignmentFlag.AlignVCenter)
        
        brand_box = QVBoxLayout()
        brand_box.setSpacing(1)
        lbl_app_name = QLabel("Dinoscreener")
        lbl_app_name.setStyleSheet("font-size: 15px; font-weight: 700; color: #FFFFFF; letter-spacing: -0.2px;")
        lbl_app_sub = QLabel("Screensaver Settings :)")
        lbl_app_sub.setStyleSheet("font-size: 11px; color: #A8A8A8;")
        brand_box.addWidget(lbl_app_name)
        brand_box.addWidget(lbl_app_sub)
        header_row.addLayout(brand_box)
        header_row.addStretch()

        self.btn_update_badge = QPushButton("Update Available")
        self.btn_update_badge.setObjectName("updateBadgeBtn")
        self.btn_update_badge.setCursor(Qt.CursorShape.PointingHandCursor)
        upgrade_icon = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ui-assets", "upgrade-twotone.svg")
        if os.path.exists(upgrade_icon):
            self.btn_update_badge.setIcon(QIcon(upgrade_icon))
            self.btn_update_badge.setIconSize(QSize(13, 13))
        self.btn_update_badge.setStyleSheet("""
            QPushButton#updateBadgeBtn {
                background-color: rgba(146, 164, 184, 0.14);
                color: #DCE5EE;
                border: 1px solid rgba(146, 164, 184, 0.28);
                border-radius: 13px;
                font-family: 'Google Sans Flex';
                font-weight: 600;
                font-size: 11px;
                padding: 4px 11px 4px 9px;
                min-height: 24px;
            }
            QPushButton#updateBadgeBtn:hover {
                background-color: rgba(146, 164, 184, 0.24);
                border-color: rgba(195, 208, 225, 0.48);
                color: #FFFFFF;
            }
            QPushButton#updateBadgeBtn:pressed {
                background-color: rgba(146, 164, 184, 0.30);
            }
        """)
        self.btn_update_badge.setVisible(False)
        self.btn_update_badge.clicked.connect(lambda: self.open_about_dialog(auto_check=False))
        header_row.addWidget(self.btn_update_badge, alignment=Qt.AlignmentFlag.AlignVCenter)

        self.btn_info = QPushButton()
        self.btn_info.setObjectName("btnInfo")
        self.btn_info.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_info.setIcon(get_or_create_info_duotone_icon(self.win_accent))
        self.btn_info.setIconSize(QSize(20, 20))
        self.btn_info.setFixedSize(30, 30)
        self.btn_info.setToolTip("About, version & updates")
        self.btn_info.setStyleSheet("""
            QPushButton#btnInfo {
                background: rgba(255, 255, 255, 0.05);
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 15px;
                outline: none;
            }
            QPushButton#btnInfo:hover {
                background: rgba(255, 255, 255, 0.14);
                border-color: rgba(255, 255, 255, 0.28);
            }
            QPushButton#btnInfo:pressed {
                background: rgba(255, 255, 255, 0.06);
            }
        """)
        self.btn_info.clicked.connect(lambda: self.open_about_dialog(auto_check=False))
        header_row.addWidget(self.btn_info, alignment=Qt.AlignmentFlag.AlignVCenter)

        root_layout.addLayout(header_row)
        
        # 2. 16:9 WIDESCREEN PREVIEW STAGE (Authentic Monitor Aspect Ratio)
        self.stage_frame = SpatialStageFrame()
        self.stage_frame.setFixedSize(576, 331)
        stage_layout = QVBoxLayout(self.stage_frame)
        stage_layout.setContentsMargins(8, 8, 8, 8)
        
        self.preview_card = QFrame()
        self.preview_card.setObjectName("previewCard")
        preview_layout = QVBoxLayout(self.preview_card)
        preview_layout.setContentsMargins(0, 0, 0, 0)
        
        start_style = self.config.get("clock_style", 0)
        self.preview = CrispAestheticFlipClock(
            accent_color=self.config.get("accent_color", self.win_accent),
            enable_win_key=self.config.get("enable_win_key", False),
            strict_exit=self.config.get("strict_exit", False),
            show_info=self.config.get("show_info", True),
            show_weather=self.config.get("show_weather", True),
            show_battery=self.config.get("show_battery", True),
            use_fahrenheit=self.config.get("use_fahrenheit", False),
            ambient_mode=self.config.get("ambient_mode", False),
            flip_ambient_lock=self.config.get("flip_ambient_lock", True),
            flip_ambient_mode=self.config.get("flip_ambient_mode", True),
            preview_mode=True,
            brightness=self.config.get("brightness", 100),
            clock_style=start_style,
            clock_scales=self.config.get("clock_scales", {"0": 0.45, "1": 0.45, "2": 0.45}),
            use_24hr=self.config.get("use_24hr", False),
            leading_zeros=self.config.get("leading_zeros", self.config.get("leading_zero", False)),
            ignore_media_keys=self.config.get("ignore_media_keys", False),
            dino_font=self.config.get("dino_font", "Bungee"),
            primary_font=self.config.get("primary_font", ""),
            character_type=self.config.get("character_type", "dino"),
            custom_character_image=self.config.get("custom_character_image", ""),
            pixel_shift=self.config.get("pixel_shift", False),
            hourly_chime=self.config.get("hourly_chime", False),
            chime_preset=self.config.get("chime_preset", "acoustic_bell"),
            chime_volume=self.config.get("chime_volume", 45),
            custom_chime_path=self.custom_chime_path
        )
        last_clock_style = self.config.get("last_clock_style", 2)
        if self.preview.clock_style == AMBIENT_ONLY and last_clock_style in range(AMBIENT_ONLY):
            self.preview.last_clock_style = last_clock_style
        self.preview.set_orbs(self.config, self.config.get("accent_color", self.win_accent), animate=False)
        self.preview.setFixedSize(560, 315) # Exact 16:9 widescreen ratio
        self.preview_card.setFixedSize(560, 315)
        preview_shape = QPainterPath()
        preview_shape.addRoundedRect(QRectF(0, 0, 560, 315), 12, 12)
        self.preview_card.setMask(QRegion(preview_shape.toFillPolygon().toPolygon()))
        self.preview.ambient_toggled.connect(self.on_ambient_shortcut)
        self.preview.scale_callback = self.on_preview_scale_scrolled
        preview_layout.addWidget(self.preview)
        stage_layout.addWidget(self.preview_card)
        root_layout.addWidget(self.stage_frame, alignment=Qt.AlignmentFlag.AlignHCenter)
        
        # 3. FLOATING COLLAPSIBLE CAPSULE (Minimized Pill that Expands on Hover)
        capsule_row = QHBoxLayout()
        capsule_row.setContentsMargins(0, 6, 0, 6)
        capsule_row.addStretch()
        
        self.mode_capsule = CollapsibleModeCapsule(win_accent=self.win_accent)
        self.mode_capsule.on_mode_changed = self.set_mode
        self.mode_capsule.pin_open = False
        capsule_slot = QWidget()
        capsule_slot.setFixedSize(self.mode_capsule._expanded_width, 38)
        self.mode_capsule.setParent(capsule_slot)
        self.mode_capsule.on_width_changed = lambda width: self.mode_capsule.move((capsule_slot.width()-width)//2, 0)
        self.mode_capsule.on_width_changed(self.mode_capsule.width())
        self.mode_buttons = self.mode_capsule.mode_buttons
        
        capsule_row.addWidget(capsule_slot)
        capsule_row.addStretch()
        root_layout.addLayout(capsule_row)
        
        # 4. THREE BALANCED SPATIAL BENTO CARDS (Rounded 14px)
        self.cards_row = QHBoxLayout()
        self.cards_row.setSpacing(12)
        self.cards_row.setContentsMargins(0, 0, 0, 0)
        cards_row = self.cards_row
        
        # === CARD 1: Mode Parameters ===
        self.card_mode = QFrame()
        self.card_mode.setObjectName("bentoCard")
        card_mode = self.card_mode
        card_mode_layout = QVBoxLayout(self.card_mode)
        card_mode_layout.setContentsMargins(14, 14, 14, 14)
        card_mode_layout.setSpacing(6)
        
        self.lbl_mode_title = QLabel("Flip Clock")
        self.lbl_mode_title.setStyleSheet("font-size: 13px; font-weight: 600; color: #FFFFFF;")
        card_mode_layout.addWidget(self.lbl_mode_title)
        
        self.pages = ModeSettingsPages()
        self.pages.currentChanged.connect(lambda _: self.pages.fit_mode(animate=False))
        self.pages.height_changed.connect(self.refit_orb_controls)
        
        # --- Page 0: Flip Clock ---
        page_flip = QWidget()
        flip_layout = QVBoxLayout(page_flip)
        flip_layout.setContentsMargins(0, 2, 0, 0)
        flip_layout.setSpacing(5)
        
        scale_header = QHBoxLayout()
        lbl_scale_title = QLabel("Clock Scale")
        lbl_scale_title.setStyleSheet("color: #E6E6E6; font-size: 11.5px; font-weight: 500;")
        init_scale = int(self.preview.clock_scales.get(str(self.preview.clock_style), 0.45) * 100)
        self.scale_slider = StudioSlider(Qt.Orientation.Horizontal)
        self.scale_slider.setRange(15, 95)
        self.scale_slider.setValue(init_scale)
        self.lbl_scale_pct = PercentageField(self.scale_slider, "Clock scale")
        scale_header.addWidget(lbl_scale_title)
        scale_header.addStretch()
        scale_header.addWidget(self.lbl_scale_pct)
        self.scale_controls = QWidget()
        scale_controls_layout = QVBoxLayout(self.scale_controls)
        scale_controls_layout.setContentsMargins(0,0,0,0)
        scale_controls_layout.setSpacing(5)
        card_mode_layout.addWidget(self.scale_controls)
        self.scale_controls.setVisible(self.preview.clock_style != 1)
        scale_controls_layout.addLayout(scale_header)
        
        scale_box = QHBoxLayout()
        scale_box.setSpacing(6)
        
        undo_style = """
            QPushButton {
                background: rgba(255, 255, 255, 0.06);
                color: #A8A8A8;
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 11px;
                font-size: 11px;
                font-weight: bold;
            }
            QPushButton:hover {
                background: rgba(255, 255, 255, 0.14);
                color: #FFFFFF;
                border-color: rgba(255, 255, 255, 0.25);
            }
        """
        btn_step_style = """
            QPushButton {
                background: rgba(255, 255, 255, 0.06);
                color: #D2D2D2;
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 12px;
                font-size: 13px;
                font-weight: bold;
            }
            QPushButton:hover {
                background: rgba(255, 255, 255, 0.15);
                color: #FFFFFF;
                border-color: rgba(255, 255, 255, 0.25);
            }
        """
        self.btn_scale_minus = QPushButton("−")
        self.btn_scale_minus.setFixedSize(24, 24)
        self.btn_scale_minus.setStyleSheet(btn_step_style)
        self.btn_scale_minus.clicked.connect(lambda: self.step_scale(-5))
        scale_box.addWidget(self.btn_scale_minus)
        
        self.scale_slider.valueChanged.connect(self.update_scale)
        self.scale_slider.setToolTip("Scroll mouse on preview or press + / − anytime to adjust scale")
        scale_box.addWidget(self.scale_slider, stretch=1)
        
        self.btn_scale_plus = QPushButton("+")
        self.btn_scale_plus.setFixedSize(24, 24)
        self.btn_scale_plus.setStyleSheet(btn_step_style)
        self.btn_scale_plus.clicked.connect(lambda: self.step_scale(5))
        scale_box.addWidget(self.btn_scale_plus)
        scale_controls_layout.addLayout(scale_box)

        # --- Hourly Bell Chime & Audio Customization ---
        self.chime_group = QWidget()
        chime_policy = self.chime_group.sizePolicy()
        chime_policy.setRetainSizeWhenHidden(True)
        self.chime_group.setSizePolicy(chime_policy)
        chime_layout = QVBoxLayout(self.chime_group)
        chime_layout.setContentsMargins(0, 2, 0, 0)
        chime_layout.setSpacing(4)
        chime_layout.addWidget(ZigzagDivider(straight=True))
        chime_row = QHBoxLayout()
        chime_row.setContentsMargins(0, 4, 0, 0)
        chime_row.setSpacing(6)
        self.hourly_chime_cb = VectorCheckBox("Hourly Chime")
        self.hourly_chime_cb.setChecked(self.config.get("hourly_chime", False))
        self.hourly_chime_cb.setToolTip("Plays a chime every hour on the hour")
        self.hourly_chime_cb.stateChanged.connect(self.on_hourly_chime_changed)
        chime_row.addWidget(self.hourly_chime_cb)
        
        self.btn_test_chime = QPushButton("Test")
        self.btn_test_chime.setToolTip("Preview chime at current volume")
        self.btn_test_chime.setFixedWidth(56)
        self.btn_test_chime.setFixedHeight(22)
        self.btn_test_chime.setStyleSheet("""
            QPushButton {
                background: rgba(255, 255, 255, 0.08);
                border: 1px solid rgba(255, 255, 255, 0.15);
                border-radius: 6px;
                color: #FFFFFF;
                font-size: 11px;
                font-weight: 600;
                padding: 0px 4px;
            }
            QPushButton:hover {
                background: rgba(255, 255, 255, 0.16);
                border-color: rgba(255, 255, 255, 0.30);
            }
        """)
        self.btn_test_chime.clicked.connect(self.test_chime_sound)
        chime_row.addWidget(self.btn_test_chime)
        chime_row.addStretch()
        chime_layout.addLayout(chime_row)

        sound_box = QHBoxLayout()
        sound_box.setSpacing(4)
        self.sound_caption = lbl_sound = QLabel("Sound")
        lbl_sound.setFixedWidth(34)
        lbl_sound.setStyleSheet("color: #E6E6E6; font-size: 11px; font-weight: 500;")
        sound_box.addWidget(lbl_sound)

        self.chime_sound_cb = QComboBox()
        self.chime_sound_cb.setObjectName("chimeSoundCombo")
        self.chime_sound_cb.setMinimumContentsLength(10)
        self.chime_sound_cb.setSizeAdjustPolicy(QComboBox.SizeAdjustPolicy.AdjustToMinimumContentsLengthWithIcon)
        self.chime_sound_cb.setToolTip("Select chime tone or drop custom audio file")
        self.refresh_chime_combobox()
        self.chime_sound_cb.currentIndexChanged.connect(self.on_chime_preset_changed)
        sound_box.addWidget(self.chime_sound_cb, stretch=1)

        self.btn_browse_sound = QPushButton("…")
        self.btn_browse_sound.setFixedSize(22, 22)
        self.btn_browse_sound.setStyleSheet(undo_style)
        self.btn_browse_sound.setToolTip("Browse or drop custom audio (.wav, .mp3, .ogg)")
        self.btn_browse_sound.clicked.connect(self.browse_custom_sound)
        sound_box.addWidget(self.btn_browse_sound)
        chime_layout.addLayout(sound_box)

        vol_box = QHBoxLayout()
        vol_box.setSpacing(4)
        self.vol_caption = lbl_vol = QLabel("Volume")
        lbl_vol.setFixedWidth(42)
        lbl_vol.setStyleSheet("color: #E6E6E6; font-size: 11px; font-weight: 500;")
        vol_box.addWidget(lbl_vol)

        init_vol = self.config.get("chime_volume", 45)
        self.chime_vol_slider = StudioSlider(Qt.Orientation.Horizontal)
        self.chime_vol_slider.setRange(5, 100)
        self.chime_vol_slider.setValue(init_vol)
        self.chime_vol_slider.setToolTip("Adjust chime playback volume")
        self.chime_vol_slider.valueChanged.connect(self.on_chime_volume_changed)
        vol_box.addWidget(self.chime_vol_slider, stretch=1)

        self.lbl_chime_vol = PercentageField(self.chime_vol_slider, "Chime volume")
        vol_box.addWidget(self.lbl_chime_vol)
        chime_layout.addLayout(vol_box)

        lbl_chime_tip = QLabel("Drop any audio file to use your own chime")
        lbl_chime_tip.setStyleSheet("color: #858585; font-size: 9.5px;")
        lbl_chime_tip.setWordWrap(True)

        self.flip_lock_cb = VectorCheckBox("Ambient Mode Lock")
        self.flip_lock_cb.setChecked(self.preview.flip_ambient_lock)
        self.flip_lock_cb.setToolTip("Give Flip Clock its own ambient setting. Press Space to change it.")
        self.flip_lock_cb.toggled.connect(self.on_flip_ambient_lock_changed)
        flip_layout.addWidget(ZigzagDivider(vertical_padding=4))
        flip_layout.addWidget(self.flip_lock_cb)
        flip_layout.addStretch()
        self.pages.addWidget(page_flip)
        
        # --- Page 1: Rotary Clock ---
        page_rotary = QWidget()
        rot_layout = QVBoxLayout(page_rotary)
        rot_layout.setContentsMargins(0, 3, 0, 0)
        rot_layout.setSpacing(6)
        
        accent_box = QHBoxLayout()
        accent_box.setSpacing(5)
        lbl_dial = QLabel("Accent")
        lbl_dial.setStyleSheet("color: #E6E6E6; font-size: 11.5px; font-weight: 500;")
        accent_box.addWidget(lbl_dial)
        
        self.swatch_buttons = []
        raw_presets = [
            get_windows_accent_color(),
            get_system_windows_accent_color(),
            "#60CDFF",
            "#10B981",
            "#F59E0B",
            "#0078D4",
        ]
        seen = set()
        preset_colors = []
        for c in raw_presets:
            cu = c.upper()
            if cu not in seen:
                seen.add(cu)
                preset_colors.append(c)
        preset_colors = preset_colors[:5]
        
        for c in preset_colors:
            s_btn = ColorSwatch(c)
            s_btn.setFixedSize(26, 26)
            s_btn.setAccessibleName(f"Accent color {c}")
            s_btn.setToolTip(f"Accent color {c}")
            s_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            s_btn.clicked.connect(lambda checked, col=c: self.set_accent_color(col))
            accent_box.addWidget(s_btn)
            self.swatch_buttons.append((c, s_btn))
            
        self.btn_custom_accent = btn_custom = QPushButton("Custom...")
        btn_custom.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_custom.setStyleSheet("""
            QPushButton {
                background: rgba(255, 255, 255, 0.06);
                color: #D2D2D2;
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 10px;
                padding: 2px 7px;
                font-size: 10.5px;
            }
            QPushButton:hover {
                background: rgba(255, 255, 255, 0.14);
                color: #FFFFFF;
                border-color: rgba(255, 255, 255, 0.25);
            }
        """)
        btn_custom.clicked.connect(self.pick_color)
        accent_box.addWidget(btn_custom)
        accent_box.addStretch()
        rot_layout.addLayout(accent_box)

        rot_layout.addWidget(ZigzagDivider(vertical_padding=1))

        self.show_battery_cb = VectorCheckBox("Show Battery")
        self.show_battery_cb.setChecked(self.config.get("show_battery", self.config.get("show_info", True)))
        self.show_battery_cb.stateChanged.connect(self.update_rotary_telemetry)
        rot_layout.addWidget(self.show_battery_cb)

        self.show_weather_cb = VectorCheckBox("Show Weather")
        self.show_weather_cb.setChecked(self.config.get("show_weather", self.config.get("show_info", True)))
        self.show_weather_cb.stateChanged.connect(self.update_rotary_telemetry)
        rot_layout.addWidget(self.show_weather_cb)
        
        self.fahrenheit_cb = VectorCheckBox("Fahrenheit Format (°F)")
        self.fahrenheit_cb.setChecked(self.config.get("use_fahrenheit", self.config.get("live_weather", False)))
        self.fahrenheit_cb.setToolTip("Toggle temperature display between Celsius (°C) and Fahrenheit (°F)")
        self.fahrenheit_cb.stateChanged.connect(self.update_rotary_telemetry)
        self.fahrenheit_cb.hide()
        self.temperature_row = QWidget()
        temperature_layout = QHBoxLayout(self.temperature_row)
        temperature_layout.setContentsMargins(0, 0, 0, 0)
        temperature_layout.setSpacing(8)
        temperature_label = QLabel("Temperature unit")
        temperature_label.setObjectName("temperatureUnitLabel")
        temperature_label.setStyleSheet("""
            QLabel#temperatureUnitLabel { background: transparent; color: #E6E6E6; font: 11px 'Google Sans Flex'; }
            QLabel#temperatureUnitLabel:disabled { color: #858585; }
        """)
        temperature_layout.addWidget(temperature_label)
        temperature_layout.addStretch()
        self.temperature_capsule, self.temperature_buttons = self.make_orb_speed_control(
            "Temperature unit", (False, True), {False: "°C", True: "°F"}
        )
        self.temperature_capsule.setFixedWidth(88)
        self.temperature_buttons[self.fahrenheit_cb.isChecked()].setChecked(True)
        self.temperature_capsule.sync_highlight(animate=False)
        self.temperature_capsule.group.buttonClicked.connect(
            lambda button: self.fahrenheit_cb.setChecked(bool(button.property("speedKey")))
        )
        def _sync_temp_pill(checked):
            target_btn = self.temperature_buttons[bool(checked)]
            if not target_btn.isChecked():
                target_btn.setChecked(True)
            self.temperature_capsule.sync_highlight(animate=self.temperature_capsule.isVisible())
        self.fahrenheit_cb.toggled.connect(_sync_temp_pill)
        temperature_layout.addWidget(self.temperature_capsule)
        rot_layout.addWidget(self.temperature_row)
        self.temperature_row.setEnabled(self.show_weather_cb.isChecked())
        self.show_weather_cb.toggled.connect(self.temperature_row.setEnabled)
        rot_layout.addStretch()
        self.pages.addWidget(page_rotary)
        
        # --- Page 2: Dino Runner ---
        page_dino = QWidget()
        dino_layout = QVBoxLayout(page_dino)
        dino_layout.setContentsMargins(0, 2, 0, 0)
        dino_layout.setSpacing(7)
        
        undo_style = """
            QPushButton {
                background: rgba(255, 255, 255, 0.06);
                color: #A8A8A8;
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 11px;
                font-size: 11px;
                font-weight: bold;
            }
            QPushButton:hover {
                background: rgba(255, 255, 255, 0.16);
                color: #FFFFFF;
                border-color: rgba(255, 255, 255, 0.25);
            }
        """
        
        # 1. Unified Font Dropdown (Curated list + Import Font option)
        font_box = QHBoxLayout()
        font_box.setSpacing(6)
        lbl_dino_font = QLabel("Font")
        lbl_dino_font.setFixedWidth(40)
        lbl_dino_font.setStyleSheet("color: #E6E6E6; font-size: 11px; font-weight: 500;")
        font_box.addWidget(lbl_dino_font)
        
        self.primary_font = self.config.get("primary_font", "")
        self.font_cb = QComboBox()
        self.refresh_font_combobox()
        self.font_cb.currentIndexChanged.connect(self.on_font_combobox_changed)
        font_box.addWidget(self.font_cb, stretch=1)
        
        self.undo_font_btn = QPushButton("↺")
        self.undo_font_btn.setFixedSize(22, 22)
        self.undo_font_btn.setStyleSheet(undo_style)
        self.undo_font_btn.setToolTip("Revert font to saved settings")
        self.undo_font_btn.clicked.connect(self.revert_font)
        self.undo_font_btn.hide()
        font_box.addWidget(self.undo_font_btn)
        dino_layout.addLayout(font_box)
        
        # 2. Unified Sprite Dropdown (Dino default + Custom sprite + Import option)
        char_box = QHBoxLayout()
        char_box.setSpacing(6)
        lbl_sprite = QLabel("Sprite")
        lbl_sprite.setFixedWidth(40)
        lbl_sprite.setStyleSheet("color: #E6E6E6; font-size: 11px; font-weight: 500;")
        char_box.addWidget(lbl_sprite)
        
        self.custom_character_image = self.config.get("custom_character_image", "")
        self.char_cb = QComboBox()
        self.refresh_char_combobox()
        self.char_cb.currentIndexChanged.connect(self.on_char_combobox_changed)
        char_box.addWidget(self.char_cb, stretch=1)
        
        self.undo_char_btn = QPushButton("↺")
        self.undo_char_btn.setFixedSize(22, 22)
        self.undo_char_btn.setStyleSheet(undo_style)
        self.undo_char_btn.setToolTip("Revert character to default Dino")
        self.undo_char_btn.clicked.connect(self.revert_character)
        self.undo_char_btn.hide()
        char_box.addWidget(self.undo_char_btn)
        dino_layout.addLayout(char_box)
        
        self.pages.addWidget(page_dino)

        page_ambient = QWidget()
        ambient_layout = QVBoxLayout(page_ambient)
        ambient_layout.setContentsMargins(0, 4, 0, 0)
        ambient_layout.setSpacing(8)
        colors_label = QLabel("Orbs Palette")
        self.orb_palette_picker = QComboBox()
        self.orb_palette_picker.setIconSize(QSize(32, 12))
        self.orb_palette_picker.addItems(["Deep Blue", "Match Theme", "Aurora Mint", "Warm Ember", "Rainbow", "Custom"])
        self.orb_palette_picker.setAccessibleName("Orbs Palette")
        colors_label.setBuddy(self.orb_palette_picker)
        palette_row = QHBoxLayout()
        palette_row.addWidget(self.orb_palette_picker, 1)
        self.custom_orb_button = QPushButton("Custom…")
        self.custom_orb_button.clicked.connect(self.pick_orb_color)
        palette_row.addWidget(self.custom_orb_button)
        speed_label = QLabel("Orb speed")
        self.orb_speed_capsule, self.orb_speed_buttons = self.make_orb_speed_control(
            "Orb speed", ORB_SPEEDS
        )
        speed_capsule = self.orb_speed_capsule
        self.orb_speed_group = speed_capsule.group

        self.orb_change_capsule, self.orb_change_buttons = self.make_orb_speed_control(
            "Color Shift", RAINBOW_PERIODS, RAINBOW_SPEED_LABELS
        )
        self.orb_change_reveal = OrbChangeReveal(9)
        self.orb_change_row = self.orb_change_reveal.row
        self.orb_change_row.setEnabled(False)
        self.orb_change_reveal.height_changed.connect(self.refit_orb_controls)
        change_layout = QHBoxLayout(self.orb_change_row)
        change_layout.setContentsMargins(0, 0, 0, 0)
        change_layout.setSpacing(10)
        change_label = QLabel("Color Shift")
        change_label.setBuddy(self.orb_change_buttons["Slow"])
        change_layout.addWidget(change_label)
        change_layout.addWidget(self.orb_change_capsule, 1)
        speed_label.setBuddy(self.orb_speed_buttons["Slow"])
        ambient_layout.addWidget(colors_label)
        ambient_layout.addLayout(palette_row)
        self.orb_motion_preview = OrbMotionPreview(self.preview)
        hint = QLabel("Orb colors also apply to clock glow.")
        hint.setWordWrap(True)
        hint.setStyleSheet("color: #858585; font-size: 9.5px;")
        ambient_layout.addWidget(hint)
        ambient_layout.addWidget(ZigzagDivider(vertical_padding=1))
        speed_header = QHBoxLayout()
        speed_header.setContentsMargins(0, 0, 0, 0)
        speed_header.setSpacing(8)
        speed_header.addWidget(speed_label)
        speed_header.addStretch()
        speed_header.addWidget(self.orb_motion_preview, alignment=Qt.AlignmentFlag.AlignVCenter)
        ambient_layout.addLayout(speed_header)
        speed_controls = QVBoxLayout()
        speed_controls.setSpacing(0)
        speed_controls.addWidget(speed_capsule)
        speed_controls.addWidget(self.orb_change_reveal)
        ambient_layout.addLayout(speed_controls)
        self.refresh_orb_settings()
        self.orb_palette_picker.currentTextChanged.connect(self.change_orb_settings)
        self.orb_speed_group.buttonClicked.connect(self.change_orb_settings)
        self.orb_change_capsule.group.buttonClicked.connect(self.change_orb_settings)
        self.pages.addWidget(page_ambient)
        card_mode_layout.addWidget(self.pages)
        card_mode_layout.addStretch(0)
        self.dino_tip = QLabel("Drop font or sprite image to customize")
        self.dino_tip.setWordWrap(True)
        self.dino_tip.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.dino_tip.setStyleSheet("color: #858585; font-size: 10px;")
        card_mode_layout.addStretch()
        card_mode_layout.addWidget(self.dino_tip)
        cards_row.addWidget(card_mode, stretch=1)
        
        # === CARD 2: Display & Atmosphere ===
        self.card_disp = QFrame()
        self.card_disp.setObjectName("bentoCard")
        card_disp = self.card_disp
        card_disp_layout = QVBoxLayout(self.card_disp)
        card_disp_layout.setContentsMargins(14, 14, 14, 14)
        card_disp_layout.setSpacing(6)
        
        lbl_disp_title = QLabel("Appearance")
        lbl_disp_title.setStyleSheet("font-size: 13px; font-weight: 600; color: #FFFFFF;")
        card_disp_layout.addWidget(lbl_disp_title)
        
        # Huge Tactile Brightness Bar
        bright_header = QHBoxLayout()
        lbl_bright_title = QLabel("Brightness")
        lbl_bright_title.setStyleSheet("color: #E6E6E6; font-size: 11.5px; font-weight: 500;")
        self.bright_slider = StudioSlider(Qt.Orientation.Horizontal)
        self.bright_slider.setRange(10, 100)
        self.bright_slider.setValue(self.config.get("brightness", 100))
        self.bright_val_label = PercentageField(self.bright_slider, "Brightness")
        bright_header.addWidget(lbl_bright_title)
        bright_header.addStretch()
        bright_header.addWidget(self.bright_val_label)
        card_disp_layout.addLayout(bright_header)
        
        bright_box = QHBoxLayout()
        bright_box.setSpacing(6)
        lbl_sun1 = QLabel("☼")
        lbl_sun1.setStyleSheet("color: #858585; font-size: 13px;")
        lbl_sun2 = QLabel("☀")
        lbl_sun2.setStyleSheet("color: #A8A8A8; font-size: 15px;")
        
        self.bright_slider.valueChanged.connect(self.update_brightness)
        bright_box.addWidget(lbl_sun1)
        bright_box.addWidget(self.bright_slider, stretch=1)
        bright_box.addWidget(lbl_sun2)
        card_disp_layout.addLayout(bright_box)
        
        # Display Toggles
        self.ambient_cb = VectorCheckBox("Ambient Mode (Space)")
        self.ambient_cb.setChecked(self.config.get("ambient_mode", self.preview.show_bg))
        self.ambient_cb.setToolTip("Soft ambient glow behind clock (press Spacebar anytime)")
        self.ambient_cb.stateChanged.connect(self.on_ambient_cb_changed)
        card_disp_layout.addWidget(self.ambient_cb)
        self.ambient_status = QLabel("Orbs are always on in this mode.")
        self.ambient_status.setWordWrap(True)
        self.ambient_status.setStyleSheet("color: #858585; font-size: 9.5px;")
        self.ambient_status_reveal = OrbChangeReveal(1)
        status_lay = QVBoxLayout(self.ambient_status_reveal.row)
        status_lay.setContentsMargins(0, 0, 0, 0)
        status_lay.setSpacing(0)
        status_lay.addWidget(self.ambient_status)
        self.ambient_status_reveal.height_changed.connect(self.fit_studio_appearance)
        caption_opacity = QGraphicsOpacityEffect(self.ambient_status)
        caption_opacity.setOpacity(0)
        self.ambient_status.setGraphicsEffect(caption_opacity)
        self.ambient_status_fade = QPropertyAnimation(caption_opacity, b"opacity", self)
        self.ambient_status_fade.setDuration(180)
        self.ambient_status_fade.setEasingCurve(QEasingCurve.Type.OutCubic)
        self.ambient_status_requested = False

        self.pixel_shift_cb = VectorCheckBox("Burn-in protection")
        self.pixel_shift_cb.setChecked(self.config.get("pixel_shift", False))
        self.pixel_shift_cb.setToolTip("Gently moves the clock to spread pixel use over time.")
        self.pixel_shift_cb.stateChanged.connect(self.update_pixel_shift)
        shift_wrap = QVBoxLayout()
        shift_wrap.setContentsMargins(0, 0, 0, 0)
        shift_wrap.setSpacing(0)
        shift_wrap.addWidget(self.pixel_shift_cb)
        shift_wrap.addWidget(self.ambient_status_reveal)
        card_disp_layout.addLayout(shift_wrap)

        self.use_24hr_cb = VectorCheckBox("24-Hour Format")
        self.use_24hr_cb.setChecked(self.config.get("use_24hr", False))
        self.use_24hr_cb.stateChanged.connect(self.update_24hr)
        card_mode_layout.insertWidget(1, self.use_24hr_cb)
        
        self.leading_zero_cb = VectorCheckBox("Leading Zero")
        self.leading_zero_cb.setChecked(self.preview.leading_zeros.get(str(start_style), False))
        self.leading_zero_cb.stateChanged.connect(self.update_leading_zero)
        card_mode_layout.insertWidget(2, self.leading_zero_cb)
        mode_hint = QFrame()
        mode_hint.setObjectName("modeKeyHint")
        mode_hint.setStyleSheet("QFrame#modeKeyHint {background: rgba(0,0,0,0.20); border: 1px solid rgba(255,255,255,0.09); border-radius: 8px;}")
        shortcuts = QGridLayout(mode_hint)
        shortcuts.setContentsMargins(12, 8, 12, 8)
        shortcuts.setHorizontalSpacing(10)
        shortcuts.setVerticalSpacing(5)
        caption = QLabel("Works while Active!")
        caption.setStyleSheet("color: #A8BACD; font-weight: 600;")
        shortcuts.addWidget(caption, 0, 0, 1, 2)
        arrows = QHBoxLayout()
        arrows.setSpacing(4)
        arrows.addWidget(ModeArrowKey(True))
        arrows.addWidget(ModeArrowKey(False))
        shortcuts.addLayout(arrows, 1, 0)
        shortcuts.addWidget(QLabel("Switch modes"), 1, 1)
        space = shortcut_keycap("Space")
        space.setFixedWidth(2 * arrows.itemAt(0).widget().width() + arrows.spacing())
        shortcuts.addWidget(space, 2, 0)
        ambient_hint = QHBoxLayout()
        ambient_hint.setSpacing(4)
        self.space_hint = QLabel("Toggles Ambient Mode")
        ambient_hint.addWidget(self.space_hint)
        self.flip_hint_icon = QLabel()
        self.flip_hint_icon.setFixedSize(15, 15)
        self.shortcut_badges = tuple(QIcon(str(Path(__file__).parent / "ui-assets" / f"badge-{name}.svg"))
                                     for name in ("flip", "rotary", "dino"))
        ambient_hint.addWidget(self.flip_hint_icon)
        ambient_hint.addStretch()
        shortcuts.addLayout(ambient_hint, 2, 1)
        shortcuts.setColumnStretch(1, 1)
        card_disp_layout.addSpacing(1)
        card_disp_layout.addWidget(mode_hint)
        card_disp_layout.addStretch()
        cards_row.addWidget(card_disp, stretch=1)
        
        # === CARD 3: System & Security ===
        self.card_sys = QFrame()
        self.card_sys.setObjectName("bentoCard")
        card_sys = self.card_sys
        card_sys_layout = QVBoxLayout(self.card_sys)
        card_sys_layout.setContentsMargins(14, 14, 14, 14)
        card_sys_layout.setSpacing(6)
        
        lbl_sys_title = QLabel("Behavior")
        lbl_sys_title.setStyleSheet("font-size: 13px; font-weight: 600; color: #FFFFFF;")
        card_sys_layout.addWidget(lbl_sys_title)

        if sys.platform.startswith("linux"):
            idle_row = QHBoxLayout()
            idle_label = QLabel("Start after inactivity")
            self.idle_delay = QComboBox()
            self.idle_delay.setAccessibleName(idle_label.text())
            idle_label.setBuddy(self.idle_delay)
            for minutes in linux_idle.DELAYS:
                self.idle_delay.addItem(f"{minutes} min" if minutes else "Off", minutes)
            selected = linux_idle.configured_minutes()
            self.idle_delay.setCurrentIndex(self.idle_delay.findData(selected))
            self.idle_delay.setToolTip("Choose a delay shorter than Plasma’s screen lock and screen-off timers.")
            idle_row.addWidget(idle_label)
            idle_row.addStretch()
            idle_row.addWidget(self.idle_delay)
            card_sys_layout.addLayout(idle_row)
            reason = linux_idle.backend_problem()
            self.idle_status = QLabel(reason)
            self.idle_status.setTextFormat(Qt.TextFormat.PlainText)
            self.idle_status.setWordWrap(True)
            self.idle_status.setVisible(bool(reason))
            self.idle_delay.setEnabled(not reason or bool(selected))
            card_sys_layout.addWidget(self.idle_status)
        
        self.strict_cb = LockExitSwitch("Lock on exit (Ctrl+Z)")
        self.strict_cb.setToolTip("Require Ctrl+Z to exit the screensaver")
        self.strict_cb.setChecked(self.config.get("strict_exit", False))
        self.strict_cb.setToolTip("Requires pressing Ctrl+Z to dismiss the screensaver")
        self.strict_cb.toggled.connect(self.update_strict_exit)
        card_sys_layout.addWidget(self.strict_cb)
        
        self.ignore_media_cb = VectorCheckBox("Ignore Media Keys")
        self.media_key_preference = self.config.get("ignore_media_keys", False)
        self.sync_media_switch()
        self.ignore_media_cb.stateChanged.connect(self.update_ignore_media)
        card_sys_layout.addWidget(self.ignore_media_cb)
        
        self.win_cb = VectorCheckBox("Allow Windows key")
        self.win_cb.setChecked(self.config.get("enable_win_key", False))
        self.win_cb.setToolTip("Use Windows key without waking screensaver")
        self.win_cb.stateChanged.connect(self.update_enable_win_key)
        card_sys_layout.addWidget(self.win_cb)
        card_sys_layout.addWidget(self.chime_group)
        self.chime_group.show()
        self.refresh_chime_enabled()
        card_sys_layout.addStretch()
        card_sys_layout.addWidget(lbl_chime_tip)
        cards_row.addWidget(card_sys, stretch=1)
        
        root_layout.addLayout(cards_row)
        
        # 5. FOOTER ACTIONS (Pill Rounded)
        footer_row = QHBoxLayout()
        footer_row.setContentsMargins(0, 0, 0, 0)
        
        self.btn_fullscreen = QPushButton()
        self.btn_fullscreen.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_fullscreen.setIcon(get_or_create_fullscreen_duotone_icon(self.win_accent))
        self.btn_fullscreen.setIconSize(QSize(20, 20))
        self.btn_fullscreen.setFixedSize(116, 34)
        self.btn_fullscreen.setText("Studio")
        self.btn_fullscreen.setAccessibleName("Open fullscreen Studio")
        self.btn_fullscreen.setToolTip("Edit settings in fullscreen Studio")
        self.btn_fullscreen.setStyleSheet("""
            QPushButton {
                background: rgba(255, 255, 255, 0.05);
                border: 1px solid rgba(255, 255, 255, 0.12);
                border-radius: 8px;
                outline: none;
            }
            QPushButton:hover {
                background: rgba(255, 255, 255, 0.12);
                border-color: rgba(255, 255, 255, 0.28);
            }
            QPushButton:pressed {
                background: rgba(255, 255, 255, 0.04);
            }
        """)
        self.btn_fullscreen.clicked.connect(self.test_fullscreen)
        footer_row.addWidget(self.btn_fullscreen)

        if sys.platform == "win32" and not sys.executable.lower().endswith(".scr"):
            footer_row.addSpacing(8)
            self.btn_set_screensaver = QPushButton("Set Screensaver")
            self.btn_set_screensaver.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_set_screensaver.setAccessibleName("Set as Windows Screensaver")
            self.btn_set_screensaver.setToolTip("Open Windows Screen Saver settings to activate Dinoscreener")
            ss_icon_base = sys._MEIPASS if getattr(sys, "frozen", False) else os.path.dirname(os.path.abspath(__file__))
            ss_icon_path = os.path.join(ss_icon_base, "ui-assets", "screensaver-twotone.svg")
            if os.path.exists(ss_icon_path):
                self.btn_set_screensaver.setIcon(QIcon(ss_icon_path))
                self.btn_set_screensaver.setIconSize(QSize(19, 19))
            self.btn_set_screensaver.setFixedHeight(34)
            self.btn_set_screensaver.setMinimumWidth(148)
            self.btn_set_screensaver.setStyleSheet("""
                QPushButton {
                    background: rgba(255, 255, 255, 0.05);
                    border: 1px solid rgba(255, 255, 255, 0.12);
                    border-radius: 8px;
                    padding: 0px 14px;
                    outline: none;
                }
                QPushButton:hover {
                    background: rgba(255, 255, 255, 0.12);
                    border-color: rgba(255, 255, 255, 0.28);
                }
                QPushButton:pressed {
                    background: rgba(255, 255, 255, 0.04);
                }
            """)
            self.btn_set_screensaver.clicked.connect(self.open_windows_screensaver_setup)
            footer_row.addWidget(self.btn_set_screensaver)

        footer_row.addStretch()
        
        btn_reset = QPushButton("Reset Defaults")
        btn_reset.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_reset.setStyleSheet("""
            QPushButton {
                background: transparent;
                color: #A8A8A8;
                border: none;
                border-radius: 14px;
                padding: 7px 14px;
                font-size: 12px;
                font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
            }
            QPushButton:hover {
                color: #F87171;
            }
        """)
        self.reset_button = btn_reset
        btn_reset.clicked.connect(self.request_reset)
        footer_row.addWidget(btn_reset)
        
        btn_apply = QPushButton("Apply")
        btn_apply.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_apply.setStyleSheet(f"""
            QPushButton {{
                background-color: {self.win_accent};
                color: {self.contrast_text};
                border: 1px solid rgba(255, 255, 255, 0.15);
                border-radius: 8px;
                padding: 7px 32px;
                font-size: 12px;
                font-weight: 600;
                font-family: 'Google Sans Flex', 'Google Sans Flex', sans-serif;
            }}
            QPushButton:hover {{
                background-color: {self.hover_accent};
            }}
            QPushButton:pressed {{
                background-color: {self.press_accent};
            }}
        """)
        btn_apply.clicked.connect(self.save_settings)
        footer_row.addWidget(btn_apply)
        root_layout.addLayout(footer_row)
        
        self.set_mode(self.preview.clock_style)

    def _fade_option(self, widget, visible, start_alpha=0.0):
        if not self.isVisible():
            widget._opt_fade_target = visible
            widget.setVisible(visible)
            return
        was_target = getattr(widget, "_opt_fade_target", not widget.isHidden())
        if was_target == visible and (not widget.isHidden()) == visible:
            return
        eff = getattr(widget, "_opt_fade_eff", None)
        if eff is None:
            eff = QGraphicsOpacityEffect(widget)
            widget.setGraphicsEffect(eff)
            widget._opt_fade_eff = eff
            anim = QVariantAnimation(widget)
            anim.setDuration(160)
            anim.setEasingCurve(QEasingCurve.Type.OutCubic)
            anim.valueChanged.connect(lambda v, e=eff: e.setOpacity(float(v)))
            widget._opt_fade_anim = anim
        widget._opt_fade_target = visible
        widget._opt_fade_anim.stop()
        if visible:
            eff.setOpacity(start_alpha)
            widget.setVisible(True)
            widget._opt_fade_anim.setStartValue(start_alpha)
            widget._opt_fade_anim.setEndValue(1.0)
            widget._opt_fade_anim.start()
        else:
            widget.setVisible(False)
            eff.setOpacity(1.0)

    def set_mode(self, idx):
        prev_idx = self.pages.currentIndex()
        self.preview.select_style(idx)
        self.refresh_ambient_controls()
        if self.preview.anim_timer.isActive():
            self.preview.anim_timer.setInterval(self.preview.target_frame_interval)
            self.preview.update()
        if hasattr(self, 'stage_frame'):
            self.stage_frame.set_stage_theme(idx, self.config.get("accent_color", self.win_accent))
        if hasattr(self, 'mode_capsule'):
            self.mode_capsule.set_current_mode(idx)
        else:
            for i, btn in enumerate(self.mode_buttons):
                btn.blockSignals(True)
                btn.setChecked(i == idx)
                btn.blockSignals(False)
        self.pages.setCurrentIndex(idx)
        if prev_idx != idx and self.isVisible():
            page_w = self.pages.currentWidget()
            eff = getattr(page_w, "_page_fade_eff", None)
            if eff is None:
                eff = QGraphicsOpacityEffect(page_w)
                page_w.setGraphicsEffect(eff)
                page_w._page_fade_eff = eff
                anim = QVariantAnimation(page_w)
                anim.setDuration(160)
                anim.setEasingCurve(QEasingCurve.Type.OutCubic)
                anim.setStartValue(0.35)
                anim.setEndValue(1.0)
                anim.valueChanged.connect(lambda v, e=eff: e.setOpacity(float(v)))
                page_w._page_fade_anim = anim
            eff.setOpacity(0.35)
            page_w._page_fade_anim.stop()
            page_w._page_fade_anim.start()
        self._fade_option(self.dino_tip, idx == 2)
        mode_layout = self.card_mode.layout()
        page_index = mode_layout.indexOf(self.pages)
        mode_layout.setStretch(page_index + 1, 1)
        self._fade_option(self.scale_controls, idx in (0, 2))
        self._fade_option(self.leading_zero_cb, idx != AMBIENT_ONLY)
        self._fade_option(self.use_24hr_cb, idx != AMBIENT_ONLY)
        self.pages.fit_mode(animate=False)
        self.refit_orb_controls()
        self.on_preview_scale_scrolled(round(self.preview.clock_scales.get(str(idx), 0.45)*100))
        self.lbl_mode_title.setText(MODE_NAMES[idx])
        self.update_swatch_highlights()
        if hasattr(self, 'leading_zero_cb'):
            checked = self.preview.leading_zeros.get(str(idx), False)
            if self.leading_zero_cb.isChecked() != checked:
                blocked = self.leading_zero_cb.blockSignals(True)
                self.leading_zero_cb.setChecked(checked)
                self.leading_zero_cb.blockSignals(blocked)
                self.leading_zero_cb.animate_thumb(checked)
        self.sync_studio_clock()
        if self.isVisible():
            self.update()

    def make_orb_speed_control(self, name, options, labels=None):
        speed_capsule = OrbSpeedCapsule()
        speed_capsule.setObjectName("orbSpeedCapsule")
        speed_capsule.setStyleSheet("""
            QPushButton#orbSpeedSegment {
                background: transparent;
                border: 1px solid transparent;
                border-radius: 12px;
                color: #A8A8A8;
                font: 500 11px 'Google Sans Flex';
            }
            QPushButton#orbSpeedSegment:hover:!checked:enabled {
                background: rgba(255,255,255,0.08);
                color: #FFFFFF;
            }
            QPushButton#orbSpeedSegment:checked {
                color: #92A4B8;
                font-weight: 600;
            }
            QPushButton#orbSpeedSegment:disabled {
                color: #777777;
            }
            QPushButton#orbSpeedSegment:checked:disabled {
                color: #858585;
                font-weight: 600;
            }
            QPushButton#orbSpeedSegment:focus {
                border-color: #92A4B8;
            }
        """)
        speed_row = QHBoxLayout(speed_capsule)
        speed_row.setContentsMargins(3, 3, 3, 3)
        speed_row.setSpacing(2)
        buttons = {}
        for key in options:
            label = key if labels is None else labels[key]
            button = QPushButton(label)
            button.setProperty("speedKey", key)
            button.setObjectName("orbSpeedSegment")
            button.setAccessibleName(f"{name}: {label}")
            button.setCheckable(True)
            button.setFixedHeight(24)
            button.setCursor(Qt.CursorShape.PointingHandCursor)
            speed_row.addWidget(button, 1)
            speed_capsule.group.addButton(button)
            buttons[key] = button
        return speed_capsule, buttons

    def refresh_orb_settings(self):
        picker = self.orb_palette_picker
        blocked = picker.blockSignals(True)
        index = picker.findText(self.config.get("orb_palette", "Deep Blue"))
        picker.setCurrentIndex(max(0, index))
        picker.blockSignals(blocked)
        speed = self.config.get("orb_speed", "Gentle")
        self.orb_speed_buttons.get(speed, self.orb_speed_buttons["Gentle"]).setChecked(True)
        self.orb_speed_capsule.sync_highlight()
        color_speed = self.config.get("orb_change_speed", "Gentle")
        self.orb_change_buttons.get(color_speed, self.orb_change_buttons["Gentle"]).setChecked(True)
        self.orb_change_capsule.sync_highlight()
        self.preview.set_orbs(self.config, self.config.get("accent_color", self.win_accent))
        self.refresh_orb_swatches()

    def change_orb_settings(self):
        self.config["orb_palette"] = self.orb_palette_picker.currentText()
        self.config["orb_speed"] = self.orb_speed_group.checkedButton().property("speedKey")
        self.config["orb_change_speed"] = self.orb_change_capsule.group.checkedButton().property("speedKey")
        self.preview.set_orbs(self.config, self.config.get("accent_color", self.win_accent))
        self.refresh_orb_swatches()
        self.preview.update()
        self.sync_studio_clock()

    def refit_orb_controls(self):
        studio = getattr(self, "studio", None)
        studio_visible = studio is not None and studio.isVisible()
        target_owner = studio if studio_visible else self.card_mode
        target_owner.setUpdatesEnabled(False)
        try:
            ambient_page = self.orb_change_reveal.parentWidget()
            if ambient_page is not None and ambient_page.layout() is not None:
                ambient_page.layout().activate()
            self.pages.fit_mode()
            if studio_visible:
                drawer = studio.left_drawer
                previous_rect = drawer.geometry()
                drawer.fit_content()
                if studio.left_open and drawer.height() != previous_rect.height():
                    studio.anim_left.stop()
                    drawer.move(drawer.x(), (studio.height() - drawer.height()) // 2)
                studio.update(previous_rect.united(drawer.geometry()).adjusted(-2, -2, 2, 2))
        finally:
            target_owner.setUpdatesEnabled(True)
            if not studio_visible:
                self.card_mode.update()

    def refresh_orb_swatches(self):
        if self.orb_change_reveal.set_expanded(self.preview.rainbow_active):
            self.refit_orb_controls()
        self.orb_motion_preview.speed = self.preview.orb_speed
        self.orb_motion_preview.update()
        picker = self.orb_palette_picker
        custom = self.config.get("orb_custom", "#7467dd")
        accent = self.config.get("accent_color", self.win_accent)
        density = picker.devicePixelRatioF()
        icon_key = (custom, accent, density)
        if getattr(self, "_orb_palette_icon_key", None) != icon_key:
            for row in range(picker.count()):
                preset = picker.itemText(row)
                colors = (tuple(RAINBOW_PALETTES[index][0] for index in (0, 2, 4))
                          if preset == "Rainbow" else orb_palette(preset, custom, accent))
                picker.setItemIcon(row, orb_palette_icon(colors, density))
            self._orb_palette_icon_key = icon_key

    def pick_orb_color(self):
        color = QColorDialog.getColor(
            QColor(self.config.get("orb_custom", "#7467dd")),
            self._get_active_dialog_parent(),
            "Choose Orb Color",
        )
        if color.isValid():
            self.config["orb_custom"] = color.name()
            self.orb_palette_picker.setCurrentText("Custom")
            self.change_orb_settings()

    def update_swatch_highlights(self):
        if not hasattr(self, 'swatch_buttons'):
            return
        curr = self.config.get("accent_color", self.win_accent).upper()
        matched = False
        for hex_code, btn in self.swatch_buttons:
            is_match = (hex_code.upper() == curr)
            matched = matched or is_match
            btn.setChecked(is_match)
            btn.update()
        custom_btn = getattr(self, 'btn_custom_accent', None)
        if custom_btn is not None:
            custom_btn.setProperty("customAccentColor", "" if matched else curr)
            custom_btn._bevel_key = None
            custom_btn.update()

    def set_accent_color(self, hex_code):
        self.config["accent_color"] = hex_code
        self.preview.set_accent_color(hex_code)
        self.preview.set_orbs(self.config, hex_code)
        self.refresh_orb_swatches()
        if hasattr(self, 'stage_frame'):
            self.stage_frame.set_stage_theme(self.preview.clock_style, hex_code)
        self.sync_studio_clock()
        if hasattr(self, 'mode_capsule'):
            self.mode_capsule.update_accent(hex_code)
        if hasattr(self, 'btn_fullscreen'):
            self.btn_fullscreen.setIcon(get_or_create_fullscreen_duotone_icon(hex_code))
        if hasattr(self, 'btn_info'):
            self.btn_info.setIcon(get_or_create_info_duotone_icon(hex_code))
        self.update_swatch_highlights()


    def pick_color(self):
        parent = self._get_active_dialog_parent()
        color = QColorDialog.getColor(QColor(self.config.get("accent_color", self.win_accent)), parent, "Select Accent Color")
        if color.isValid():
            self.set_accent_color(color.name())

    def update_scale(self, val):
        self.lbl_scale_pct.setText(f"{val}%")
        key = str(self.preview.clock_style)
        self.preview.clock_scales[key] = val / 100.0
        self.config["clock_scales"][key] = val / 100.0
        self.preview.update()
        self.sync_studio_clock()

    def step_scale(self, delta):
        if self.preview.clock_style != AMBIENT_ONLY and hasattr(self, 'scale_slider'):
            new_val = max(15, min(95, self.scale_slider.value() + delta))
            self.scale_slider.setValue(new_val)

    def refresh_ambient_controls(self):
        locked = self.preview.ambient_locked
        was_checked = self.ambient_cb.isChecked()
        blocked = self.ambient_cb.blockSignals(True)
        self.ambient_cb.setChecked(self.preview.show_bg)
        self.ambient_cb.blockSignals(blocked)
        if was_checked != self.ambient_cb.isChecked():
            self.ambient_cb.animate_thumb(self.ambient_cb.isChecked())
        ambient_only = self.preview.clock_style == AMBIENT_ONLY
        self.ambient_cb.setEnabled(not (locked or ambient_only))
        self.pixel_shift_cb.setToolTip(
            "Slowly shifts the orb field to spread pixel use over time." if ambient_only else
            "Gently moves the clock to spread pixel use over time."
        )
        self.set_ambient_caption_visible(ambient_only)
        self.space_hint.setText("Return to last clock" if ambient_only else "Toggles Ambient Mode")
        self.ambient_cb.setToolTip(
            "Ambient orbs stay on in this mode." if ambient_only else
            "Flip Clock remembers its own glow. Press Space to toggle it." if locked else
            "Press Space to toggle the ambient glow."
        )
        if ambient_only or locked:
            mode = self.preview.last_clock_style if ambient_only else 0
            self.flip_hint_icon.setPixmap(self.shortcut_badges[mode].pixmap(
                self.flip_hint_icon.size(), self.flip_hint_icon.devicePixelRatioF()
            ))
            description = f"Return to {MODE_NAMES[mode]}" if ambient_only else "Flip Clock only"
            self.flip_hint_icon.setAccessibleName(description)
            self.flip_hint_icon.setToolTip(description)
        self.flip_hint_icon.setVisible(ambient_only or locked)
        self.fit_studio_appearance()

    def fit_studio_appearance(self):
        studio = getattr(self, "studio", None)
        if studio is None or not studio.isVisible():
            return
        drawer = studio.top_drawer
        previous_size = drawer.size()
        drawer.fit_content()
        if drawer.size() != previous_size and studio.anim_top.state() != QPropertyAnimation.State.Running:
            y = 24 if studio.top_open else -drawer.height() - 20
            drawer.move((studio.width() - drawer.width()) // 2, y)

    def set_ambient_caption_visible(self, visible):
        if self.ambient_status_requested == visible:
            return
        self.ambient_status_requested = visible
        self.ambient_status_reveal.set_expanded(visible)
        fade = self.ambient_status_fade
        fade.stop()
        effect = self.ambient_status.graphicsEffect()
        target = float(visible)
        if not self.ambient_status_reveal.isVisible():
            effect.setOpacity(target)
            return
        fade.setStartValue(effect.opacity())
        fade.setEndValue(target)
        fade.start()

    def on_ambient_shortcut(self):
        if self.pages.currentIndex() != self.preview.clock_style:
            self.set_mode(self.preview.clock_style)
        self.refresh_ambient_controls()
        self.set_reset_state(0)
        self.sync_studio_clock()

    def on_flip_ambient_lock_changed(self, checked):
        self.preview.flip_ambient_lock = checked
        self.refresh_ambient_controls()
        self.preview.anim_timer.setInterval(self.preview.target_frame_interval)
        self.preview.update()
        self.sync_studio_clock()

    def on_ambient_cb_changed(self, state=None):
        val = self.ambient_cb.isChecked()
        self.preview.ambient_preference = val
        self.preview.anim_timer.setInterval(self.preview.target_frame_interval)
        self.config["ambient_mode"] = val
        self.preview.update()
        self.sync_studio_clock()

    def refresh_chime_enabled(self):
        enabled = self.hourly_chime_cb.isChecked()
        for label in (self.sound_caption, self.vol_caption):
            label.setStyleSheet("color: " + ("#E6E6E6" if enabled else "#858585") + "; font-size: 11px;")
        for control in (self.btn_test_chime, self.chime_sound_cb, self.btn_browse_sound,
                        self.chime_vol_slider, self.lbl_chime_vol):
            control.setEnabled(enabled)

    def on_hourly_chime_changed(self, state=None):
        self.refresh_chime_enabled()
        val = self.hourly_chime_cb.isChecked()
        self.preview.hourly_chime = val
        self.config["hourly_chime"] = val
        self.sync_studio_clock()

    def refresh_chime_combobox(self):
        if not hasattr(self, 'chime_sound_cb'):
            return
        self.chime_sound_cb.blockSignals(True)
        self.chime_sound_cb.clear()
        current_preset = self.config.get("chime_preset", "acoustic_bell")
        selected_idx = 0
        for idx, (key, label) in enumerate(CHIME_PRESETS):
            self.chime_sound_cb.addItem(label, key)
            if key == current_preset and not getattr(self, 'custom_chime_path', ''):
                selected_idx = idx
        if getattr(self, 'custom_chime_path', '') and os.path.exists(self.custom_chime_path):
            base_name = os.path.splitext(os.path.basename(self.custom_chime_path))[0]
            display_name = f"Custom ({base_name[:12]})"
            self.chime_sound_cb.addItem(display_name, "custom")
            if current_preset == "custom":
                selected_idx = self.chime_sound_cb.count() - 1
        self.chime_sound_cb.setCurrentIndex(selected_idx)
        self.chime_sound_cb.blockSignals(False)

    def on_chime_preset_changed(self, idx):
        key = self.chime_sound_cb.currentData()
        if key == "custom":
            self.config["chime_preset"] = "custom"
            self.preview.chime_preset = "custom"
        else:
            self.config["chime_preset"] = key
            self.preview.chime_preset = key
        self.sync_studio_clock()

    def on_chime_volume_changed(self, val):
        self.lbl_chime_vol.setText(f"{val}%")
        self.config["chime_volume"] = val
        self.preview.chime_volume = val
        self.sync_studio_clock()

    def test_chime_sound(self):
        preset = self.chime_sound_cb.currentData() if hasattr(self, 'chime_sound_cb') else "acoustic_bell"
        vol = self.chime_vol_slider.value() if hasattr(self, 'chime_vol_slider') else 45
        c_path = getattr(self, 'custom_chime_path', '')
        play_chime(preset=preset, volume=vol, custom_path=c_path if preset == "custom" else "")

    def browse_custom_sound(self):
        parent = self._get_active_dialog_parent()
        file, _ = QFileDialog.getOpenFileName(parent, "Select Audio File", "", "Audio Files (*.wav *.mp3 *.ogg *.flac)")
        if file:
            self.handle_sound_import(file)

    def handle_sound_import(self, path):
        if not path or not os.path.exists(path):
            return
        try:
            size = os.path.getsize(path)
            if size <= 0 or size > 25 * 1024 * 1024:
                raise ValueError("Audio file must be between 1 byte and 25 MB.")
            if path.lower().endswith(".wav"):
                with wave.open(path, "rb") as w:
                    if w.getnframes() <= 0:
                        raise ValueError("WAV file contains no audio frames.")
        except Exception as exc:
            QMessageBox.warning(self._get_active_dialog_parent(), "Invalid Audio File", f"Could not load chime audio:\n{exc}")
            self.refresh_chime_combobox()
            return
        self.custom_chime_path = path
        self.config["custom_chime_path"] = path
        self.config["chime_preset"] = "custom"
        self.preview.custom_chime_path = path
        self.preview.chime_preset = "custom"
        self.refresh_chime_combobox()
        self.test_chime_sound()
        self.sync_studio_clock()

    def on_bg_update_checked(self, has_update, latest_tag, body, download_url):
        if has_update:
            self.latest_update_info = (latest_tag, body, download_url)
            if hasattr(self, 'btn_update_badge'):
                self.btn_update_badge.setText(f"Update {latest_tag}")
                if not self.btn_update_badge.isVisible():
                    eff = getattr(self, '_update_badge_opacity', None)
                    if eff is None:
                        eff = QGraphicsOpacityEffect(self.btn_update_badge)
                        self.btn_update_badge.setGraphicsEffect(eff)
                        self._update_badge_opacity = eff
                    eff.setOpacity(0.0)
                    self.btn_update_badge.setVisible(True)
                    anim = QPropertyAnimation(eff, b"opacity", self)
                    anim.setDuration(180)
                    anim.setStartValue(0.0)
                    anim.setEndValue(1.0)
                    anim.setEasingCurve(QEasingCurve.Type.OutCubic)
                    self._update_badge_anim = anim
                    anim.start()
            if getattr(self, 'studio', None) is not None and hasattr(self.studio, 'btn_info'):
                self.studio.btn_info.set_has_update(True)

    def open_about_dialog(self, auto_check=False):
        dlg = AboutDialog(self, win_accent=self.win_accent, auto_check=auto_check)
        if hasattr(self, 'latest_update_info') and self.latest_update_info:
            latest_tag, body, download_url = self.latest_update_info
            dlg.on_update_result(True, latest_tag, body, download_url)
        dlg.setWindowOpacity(0.0)
        fade = QVariantAnimation(dlg)
        fade.setDuration(180)
        fade.setEasingCurve(QEasingCurve.Type.OutCubic)
        fade.setStartValue(0.0)
        fade.setEndValue(1.0)
        fade.valueChanged.connect(lambda v: dlg.setWindowOpacity(float(v)))
        QTimer.singleShot(0, fade.start)
        dlg.exec()

    def update_leading_zero(self, state=None):
        val = self.leading_zero_cb.isChecked()
        self.preview.leading_zeros[str(self.preview.clock_style)] = val
        self.preview.update()
        self.sync_studio_clock()

    def update_brightness(self, val):
        self.bright_val_label.setText(f"{val}%")
        self.preview.set_brightness(val)
        self.sync_studio_clock()

    def update_24hr(self, state=None):
        self.preview.use_24hr = self.use_24hr_cb.isChecked()
        self.preview.update()
        self.sync_studio_clock()

    def update_rotary_telemetry(self, state=None):
        self.preview.show_weather = self.show_weather_cb.isChecked()
        self.preview.show_battery = self.show_battery_cb.isChecked()
        self.preview.use_fahrenheit = self.fahrenheit_cb.isChecked()
        self.config["show_weather"] = self.show_weather_cb.isChecked()
        self.config["show_battery"] = self.show_battery_cb.isChecked()
        self.config["use_fahrenheit"] = self.fahrenheit_cb.isChecked()
        self.preview.update()
        self.sync_studio_clock()

    def update_pixel_shift(self, state=None):
        val = self.pixel_shift_cb.isChecked()
        self.preview.pixel_shift = val
        self.config["pixel_shift"] = val
        self.preview.update()
        self.sync_studio_clock()

    def refresh_font_combobox(self):
        if not hasattr(self, 'font_cb'):
            return
        self.font_cb.blockSignals(True)
        self.font_cb.clear()
        
        presets = [
            ("Bungee (Default)", "Bungee"),
            ("Google Sans", "Google Sans"),
            ("Segoe UI Variable", "Segoe UI Variable Display"),
            ("Google Sans Flex", "Google Sans Flex"),
            ("Arial Black", "Arial Black"),
            ("Consolas", "Consolas"),
        ]
        for label, family in presets:
            self.font_cb.addItem(label, family)
            
        if getattr(self, 'primary_font', '') and os.path.exists(self.primary_font):
            custom_fam = getattr(self.preview, "primary_font_family", "")
            if not custom_fam or custom_fam == "Google Sans":
                font_id = QFontDatabase.addApplicationFont(self.primary_font)
                if font_id != -1:
                    fams = QFontDatabase.applicationFontFamilies(font_id)
                    if fams:
                        custom_fam = fams[0]
                        self.preview.primary_font_family = custom_fam
            if not custom_fam:
                custom_fam = os.path.splitext(os.path.basename(self.primary_font))[0]
            self.font_cb.addItem(f"Custom: {custom_fam}", self.primary_font)
            
        self.font_cb.addItem("📁 Import Font (.ttf / .otf)...", "__IMPORT__")
        
        current_dino = getattr(self.preview, "dino_font", "Bungee")
        target_idx = 0
        if self.primary_font and os.path.exists(self.primary_font) and (current_dino == getattr(self.preview, "primary_font_family", "") or current_dino == self.primary_font):
            target_idx = self.font_cb.count() - 2
        else:
            for i in range(self.font_cb.count()):
                if self.font_cb.itemData(i) == current_dino:
                    target_idx = i
                    break
                    
        self.font_cb.setCurrentIndex(max(0, target_idx))
        self.font_cb.blockSignals(False)
        self.check_font_changed()

    def on_font_combobox_changed(self, idx):
        if idx < 0:
            return
        data = self.font_cb.itemData(idx)
        if data == "__IMPORT__":
            self.import_primary_font()
        elif str(data).lower().endswith((".ttf", ".otf")) or (getattr(self, 'primary_font', '') and data == self.primary_font):
            custom_fam = getattr(self.preview, "primary_font_family", "")
            if not custom_fam:
                custom_fam = os.path.splitext(os.path.basename(self.primary_font))[0]
            self.preview.dino_font = custom_fam
            self.preview.primary_font = self.primary_font
            self.preview.update()
            self.check_font_changed()
            self.sync_studio_clock()
        else:
            self.preview.dino_font = str(data)
            self.preview.update()
            self.check_font_changed()
            self.sync_studio_clock()

    def handle_font_import(self, path):
        if not path or not os.path.exists(path):
            return
        try:
            size = os.path.getsize(path)
            if size <= 0 or size > 25 * 1024 * 1024:
                raise ValueError("Font file must be between 1 byte and 25 MB.")
        except OSError as exc:
            QMessageBox.warning(self._get_active_dialog_parent(), "Invalid Font File", f"Could not read font file:\n{exc}")
            self.refresh_font_combobox()
            return
        except ValueError as exc:
            QMessageBox.warning(self._get_active_dialog_parent(), "Invalid Font File", str(exc))
            self.refresh_font_combobox()
            return
        font_id = QFontDatabase.addApplicationFont(path)
        if font_id == -1:
            QMessageBox.warning(self._get_active_dialog_parent(), "Invalid Font File", "That file is not a valid TrueType or OpenType font.")
            self.refresh_font_combobox()
            return
        families = QFontDatabase.applicationFontFamilies(font_id)
        family = families[0] if families else os.path.splitext(os.path.basename(path))[0]
        self.primary_font = path
        self.preview.primary_font = path
        self.preview.primary_font_family = family
        self.preview.dino_font = family
        self.refresh_font_combobox()
        self.preview.update()
        self.check_font_changed()
        self.sync_studio_clock()

    def import_primary_font(self):
        parent = self._get_active_dialog_parent()
        file, _ = QFileDialog.getOpenFileName(parent, "Select Font File", "", "Font Files (*.ttf *.otf)")
        if file:
            self.handle_font_import(file)
        else:
            self.refresh_font_combobox()

    def check_font_changed(self):
        if not hasattr(self, 'undo_font_btn') or not hasattr(self, 'saved_dino_font'):
            return
        current_primary = getattr(self, 'primary_font', "")
        current_dino = getattr(self.preview, 'dino_font', "Bungee")
        has_changed = (current_primary != self.saved_primary_font) or (current_dino != self.saved_dino_font)
        self.undo_font_btn.setVisible(has_changed)

    def revert_font(self):
        if self.saved_primary_font and os.path.exists(self.saved_primary_font):
            self.primary_font = self.saved_primary_font
            font_id = QFontDatabase.addApplicationFont(self.primary_font)
            family = ""
            if font_id != -1:
                families = QFontDatabase.applicationFontFamilies(font_id)
                if families:
                    family = families[0]
            self.preview.primary_font = self.primary_font
            self.preview.primary_font_family = family
            self.preview.dino_font = self.saved_dino_font if self.saved_dino_font else family
        else:
            self.primary_font = ""
            self.preview.primary_font = ""
            self.preview.primary_font_family = "" if sys.platform.startswith("linux") else "Google Sans"
            self.preview.dino_font = self.saved_dino_font if self.saved_dino_font else "Bungee"
            
        self.refresh_font_combobox()
        self.preview.update()
        self.check_font_changed()
        self.sync_studio_clock()

    def refresh_char_combobox(self):
        if not hasattr(self, 'char_cb'):
            return
        self.char_cb.blockSignals(True)
        self.char_cb.clear()
        
        self.char_cb.addItem("Dino (Default)", "dino")
        
        if getattr(self, 'custom_character_image', '') and os.path.exists(self.custom_character_image):
            img_name = os.path.basename(self.custom_character_image)
            self.char_cb.addItem(f"Custom: {img_name}", self.custom_character_image)
            
        self.char_cb.addItem("📁 Import Sprite Image...", "__IMPORT__")
        
        curr_type = getattr(self.preview, "character_type", "dino").lower()
        if curr_type == "custom" and getattr(self, 'custom_character_image', '') and os.path.exists(self.custom_character_image):
            self.char_cb.setCurrentIndex(1)
        else:
            self.char_cb.setCurrentIndex(0)
            
        self.char_cb.blockSignals(False)
        self.check_char_changed()

    def on_char_combobox_changed(self, idx):
        if idx < 0:
            return
        data = self.char_cb.itemData(idx)
        if data == "__IMPORT__":
            self.import_character()
        elif data == "dino":
            self.preview.character_type = "dino"
            self.preview.update()
            self.check_char_changed()
            self.sync_studio_clock()
        else:
            self.preview.character_type = "custom"
            self.preview.set_custom_character(str(data))
            self.preview.update()
            self.check_char_changed()
            self.sync_studio_clock()

    def handle_character_import(self, path):
        if not path or not os.path.exists(path):
            return
        try:
            size = os.path.getsize(path)
            if size <= 0 or size > 15 * 1024 * 1024:
                raise ValueError("Sprite image must be between 1 byte and 15 MB.")
            from PyQt6.QtGui import QImageReader
            reader = QImageReader(path)
            img_size = reader.size()
            if img_size.isValid() and (img_size.width() > 4096 or img_size.height() > 4096):
                raise ValueError("Sprite image dimensions must not exceed 4096×4096 pixels.")
        except Exception as exc:
            QMessageBox.warning(self._get_active_dialog_parent(), "Invalid Sprite Image", f"Could not load sprite image:\n{exc}")
            self.refresh_char_combobox()
            return
        probe = QPixmap(path)
        if probe.isNull():
            QMessageBox.warning(self._get_active_dialog_parent(), "Invalid Sprite Image", "That file is not a supported or readable image.")
            self.refresh_char_combobox()
            return
        self.custom_character_image = path
        self.preview.character_type = "custom"
        self.preview.set_custom_character(path)
        self.refresh_char_combobox()
        self.preview.update()
        self.check_char_changed()
        self.sync_studio_clock()

    def import_character(self):
        parent = self._get_active_dialog_parent()
        file, _ = QFileDialog.getOpenFileName(parent, "Select Character Image", "", "Image Files (*.png *.jpg *.jpeg *.bmp *.webp)")
        if file:
            self.handle_character_import(file)
        else:
            self.refresh_char_combobox()

    def check_char_changed(self):
        if not hasattr(self, 'undo_char_btn') or not hasattr(self, 'char_cb'):
            return
        curr_type = getattr(self.preview, 'character_type', 'dino').capitalize()
        curr_img = getattr(self, 'custom_character_image', "")
        has_changed = (curr_type != self.saved_char_type) or (curr_img != self.saved_char_image)
        self.undo_char_btn.setVisible(has_changed)

    def revert_character(self):
        if self.saved_char_image and os.path.exists(self.saved_char_image):
            self.custom_character_image = self.saved_char_image
            self.preview.set_custom_character(self.custom_character_image)
        else:
            self.saved_char_image = ""
            self.custom_character_image = ""
            self.preview.set_custom_character("")

        target_type = self.saved_char_type if (self.saved_char_type == "Custom" and getattr(self, 'custom_character_image', '')) else "Dino"
        self.saved_char_type = target_type
        self.preview.character_type = target_type.lower()
        self.refresh_char_combobox()
        self.preview.update()
        self.check_char_changed()
        self.sync_studio_clock()

    def keyPressEvent(self, event):
        super().keyPressEvent(event)

    def paintEvent(self, event):
        opt = QStyleOption()
        opt.initFrom(self)
        p = QPainter(self)
        self.style().drawPrimitive(QStyle.PrimitiveElement.PE_Widget, opt, p, self)
        p.end()
        super().paintEvent(event)


def main():
    if sys.platform.startswith("linux") and "--idle-fire" in sys.argv:
        return linux_idle.main(["fire"])
    if sys.platform.startswith("linux") and os.environ.get("XDG_RUNTIME_DIR"):
        automatic = "--from-idle" in sys.argv
        display_lock = linux_idle.hold_display(automatic)
        if automatic and display_lock is None:
            return 0
    QApplication.setHighDpiScaleFactorRoundingPolicy(Qt.HighDpiScaleFactorRoundingPolicy.PassThrough)
    app = QApplication(sys.argv)
    if sys.platform.startswith("linux"):
        app.setDesktopFileName(linux_idle.APP_ID)
        app.setApplicationName(linux_idle.APP_ID)
        if "--from-idle" in sys.argv and not linux_idle.monitor_session(app):
            return 0
    load_ui_font()
    
    ui_font = QFont(["Google Sans Flex", "Segoe UI Emoji", "Arial", "sans-serif"])
    ui_font.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
    ui_font.setHintingPreference(QFont.HintingPreference.PreferNoHinting)
    app.setFont(ui_font)
    
    logo_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "app_icon.png")
    if getattr(sys, 'frozen', False):
        logo_path = os.path.join(sys._MEIPASS, "app_icon.png")
    if os.path.exists(logo_path):
        app.setWindowIcon(QIcon(os.path.join(os.path.dirname(logo_path), "app_icon_taskbar.png")))
        
    load_clock_font()

    # Parse CLI arguments for Windows & Linux
    # Windows passes: '/c', '/p65535', or '/s'
    # Linux / standard CLI passes: '--settings', '--config', '-c', '--fullscreen', '-s'
    # If no arguments are passed on Linux desktop, default to Settings Dialog ('c')
    # If Windows screensaver idle invokes with '/s', run fullscreen ('s')
    mode = 'c' if (sys.platform.startswith("linux") and len(sys.argv) == 1) else 's'
    for arg in sys.argv[1:]:
        arg_lower = arg.lower()
        if arg_lower in ('/c', '-c', '--c', '--config', '--settings', '-settings', 'config', 'settings'):
            mode = 'c'
        elif arg_lower.startswith('/c') or arg_lower.startswith('-c'):
            mode = 'c'
        elif arg_lower.startswith('/p') or arg_lower.startswith('-p'):
            mode = 'p'
        elif arg_lower in ('/s', '-s', '--s', '--fullscreen', '-fullscreen', 'fullscreen'):
            mode = 's'
        elif arg_lower.startswith('/s') or arg_lower.startswith('-s'):
            mode = 's'
            
    config_dir = get_app_config_dir()
    config_path = os.path.join(config_dir, 'config.json')
    
    if '--demo-verify' in sys.argv:
        mode = 'c'
        config_path = os.path.join(os.path.dirname(os.path.abspath(sys.executable)), 'demo-qa-config.json')
    if mode == 'c':
        app.setQuitOnLastWindowClosed(False)
        dialog = SettingsDialog(config_path)
        dialog.show()
        if '--demo-verify' in sys.argv:
            def verify_packaged_demo():
                import traceback
                report = {'passed': False, 'checks': [], 'errors': []}
                sys.excepthook = lambda kind, error, tb: report['errors'].append(str(error))
                output = os.path.dirname(os.path.abspath(sys.executable))
                try:
                    cards = (dialog.card_mode, dialog.card_disp, dialog.card_sys)
                    for mode_index in range(len(MODE_NAMES)):
                        dialog.set_mode(mode_index)
                        app.processEvents()
                        save_demo_capture(dialog,os.path.join(output, f'packaged-mode-{mode_index}.png'))
                        surface=getattr(dialog.preview,'_gpu_surface',None)
                        if surface is not None and surface.isValid():
                            frame = surface.grabFramebuffer()
                            for x, y in ((0,0),(frame.width()-1,0),(0,frame.height()-1),(frame.width()-1,frame.height()-1)):
                                assert frame.pixelColor(x,y).alpha() == 0, 'Uncleared preview corner'
                            frame.save(os.path.join(output,f'packaged-gpu-mode-{mode_index}.png'))
                            report.setdefault('render_backends',[]).append(surface.engine_name)
                        else:report.setdefault('render_backends',[]).append('Raster fallback')
                        dialog.test_fullscreen()
                        studio = dialog.studio
                        app.processEvents()
                        canvas = studio.clock
                        for offset in range(1, len(MODE_NAMES) + 1):
                            next_mode = (mode_index + offset) % len(MODE_NAMES)
                            studio.mode_capsule.expand()
                            studio.mode_capsule.mode_buttons[next_mode].click()
                            app.processEvents()
                            assert studio.clock is canvas and canvas.isVisible() and studio.isFullScreen()
                            assert canvas.clock_style == next_mode == dialog.pages.currentIndex()
                            assert not dialog.preview.anim_timer.isActive()
                            gpu = canvas._gpu_surface
                            if gpu is not None and gpu.isValid():
                                # The glow intentionally fades in from black on a mode change.
                                if next_mode == AMBIENT_ONLY:
                                    from PyQt6.QtTest import QTest
                                    QTest.qWait(550)
                                minimum_lightness = 3 if next_mode == AMBIENT_ONLY else 30
                                sample = gpu.grabFramebuffer().scaled(96, 54, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.SmoothTransformation)
                                assert any(sample.pixelColor(x, y).lightness() > minimum_lightness
                                           for y in range(sample.height()) for x in range(sample.width())), "Empty Studio frame"
                        studio.show_about()
                        deadline_about = time.monotonic() + 0.22
                        while time.monotonic() < deadline_about:
                            app.processEvents()
                        close = studio.about_modal.findChild(QPushButton, 'closeIconBtn')
                        assert close.width() == close.height() == 36 and close.accessibleName() == 'Close About'
                        panel = studio.about_modal
                        assert close.y() == panel.width() - close.x() - close.width(), "Unequal close button insets"
                        save_demo_capture(studio,os.path.join(output, f'packaged-studio-frost-{mode_index}.png'))
                        from PyQt6.QtGui import QMouseEvent
                        close_point = close.mapToGlobal(close.rect().center())
                        for kind in (QEvent.Type.MouseButtonPress, QEvent.Type.MouseButtonRelease):
                            held = Qt.MouseButton.LeftButton if kind == QEvent.Type.MouseButtonPress else Qt.MouseButton.NoButton
                            event = QMouseEvent(kind, QPointF(studio.clock.mapFromGlobal(close_point)), QPointF(close_point),
                                                Qt.MouseButton.LeftButton, held, Qt.KeyboardModifier.NoModifier)
                            app.sendEvent(studio.clock, event)
                        deadline_about = time.monotonic() + 0.40
                        while time.monotonic() < deadline_about and studio.about_modal.isVisible():
                            app.processEvents()
                        assert not studio.about_modal.isVisible(), "Studio About X did not dismiss via canvas"
                        from PyQt6.QtGui import QEnterEvent
                        for edge in ('left','top','right'):
                            grabber = getattr(studio, edge+'_grabber')
                            point = grabber.rect().center()
                            app.sendEvent(grabber,QEnterEvent(QPointF(point),QPointF(point),QPointF(grabber.mapToGlobal(point))))
                            studio.refresh_frosted_panels()
                            drawer = getattr(studio,edge+'_drawer')
                            assert getattr(studio,edge+'_open') and drawer.frosted_backdrop is not None
                            assert drawer.frosted_origin == getattr(studio,'anim_'+edge).endValue()
                            assert drawer.card.parentWidget() is drawer
                            assert drawer.contentsRect().contains(drawer.card.geometry())
                        assert '#92A4B8' in studio.action_dock.btn_apply.styleSheet()
                        from PyQt6.QtGui import QMouseEvent
                        button = studio.action_dock.btn_exit
                        point = button.mapToGlobal(button.rect().center())
                        for event_type in (QEvent.Type.MouseButtonPress,QEvent.Type.MouseButtonRelease):
                            event = QMouseEvent(event_type, QPointF(studio.clock.mapFromGlobal(point)), QPointF(point), Qt.MouseButton.LeftButton, Qt.MouseButton.LeftButton if event_type==QEvent.Type.MouseButtonPress else Qt.MouseButton.NoButton, Qt.KeyboardModifier.NoModifier)
                            app.sendEvent(studio.clock, event)
                        app.processEvents()
                        assert dialog.studio is None
                        assert all(dialog.cards_row.indexOf(card) >= 0 for card in cards)
                        owner = dialog.cards_row.parentWidget()
                        assert all(card.parentWidget() is owner for card in cards)
                        assert all(dialog.cards_row.geometry().contains(card.geometry()) for card in cards)
                        assert all(cards[index].geometry().right() < cards[index+1].geometry().left() for index in (0,1))
                        save_demo_capture(dialog,os.path.join(output,f'packaged-after-studio-{mode_index}.png'))
                        report['checks'].append(f'mode {mode_index}: clean GPU preview corners, larger About close, three hover/frost paths, purple buttons, Studio exit, real cards restored')
                    dialog.save_config()
                    assert not report['errors'], report['errors']
                    report['passed'] = True
                except Exception:
                    report['errors'].append(traceback.format_exc())
                with open(os.path.join(output, 'packaged-qa.json'), 'w', encoding='utf-8') as file:
                    json.dump(report, file, indent=2)
                app.exit(0 if report['passed'] else 1)
            QTimer.singleShot(200, verify_packaged_demo)
        rc = 0
        try:
            rc = app.exec()
        finally:
            dialog._prepare_exit()
            for worker in app.findChildren(QThread):
                if worker is not getattr(app, '_rotary_weather', None) and worker.isRunning():
                    worker.wait(2000)
            dialog.close()
            dialog.deleteLater()
            app.processEvents()
            del dialog
            app.processEvents()
        return rc
    elif mode == 'p':
        # Preview mode inside small settings window. Not supported gracefully in PyQt without heavy win32 embedding.
        return 0
        
    # Standard full screen start mode
    default_config = {
        "accent_color": "#8F96BF",
        "show_info": True,
        "show_weather": True,
        "show_battery": True,
        "use_fahrenheit": False,
        "ambient_mode": False,
        "strict_exit": False,
        "enable_win_key": False,
        "brightness": 100,
        "clock_style": 2,
        "clock_scales": {"0": 0.45, "1": 0.45, "2": 0.45},
        "use_24hr": False,
        "live_weather": False,
        "pixel_shift": False,
        "hourly_chime": False,
        "chime_preset": "acoustic_bell",
        "chime_volume": 45,
        "custom_chime_path": "",
        "primary_font": "",
        "dino_font": "Bungee",
        "character_type": "dino",
        "custom_character_image": "",
        "last_update_check": 0.0,
        "last_notified_tag": "",
        "update_etag": "",
    }
    
    if os.path.exists(config_path):
        try:
            with open(config_path, 'r', encoding='utf-8') as f:
                loaded = json.load(f)
            default_config = sanitize_desktop_config(default_config, loaded)
        except Exception:
            pass
            
    if default_config.get('accent_color') == '#D0D0D0':
        default_config['accent_color'] = get_windows_accent_color()
    idle_update_state = {"lock": threading.Lock(), "pending_toast": ""}
    if should_run_idle_update_check(default_config):
        threading.Thread(
            target=perform_idle_update_check,
            args=(config_path, default_config, idle_update_state),
            daemon=True,
        ).start()
    screens = QApplication.screens() or [None]
    clocks = []
    for idx, scr in enumerate(screens):
        clocks.append(CrispAestheticFlipClock(
            accent_color=default_config["accent_color"], 
            enable_win_key=default_config["enable_win_key"], 
            strict_exit=default_config["strict_exit"],
            show_info=default_config["show_info"],
            show_weather=default_config.get("show_weather", default_config.get("show_info", True)),
            show_battery=default_config.get("show_battery", default_config.get("show_info", True)),
            use_fahrenheit=default_config.get("use_fahrenheit", default_config.get("live_weather", False)),
            ambient_mode=default_config.get("ambient_mode", False),
            flip_ambient_lock=default_config.get("flip_ambient_lock", True),
            flip_ambient_mode=default_config.get("flip_ambient_mode", True),
            brightness=default_config.get("brightness", 100),
            clock_style=default_config.get("clock_style", 1),
            clock_scales=default_config.get("clock_scales", {"0": 0.45, "1": 0.45, "2": 0.45}),
            use_24hr=default_config.get("use_24hr", False),
            leading_zeros=default_config.get("leading_zeros", default_config.get("leading_zero")),
            config_path=config_path,
            full_config=default_config,
            ignore_media_keys=default_config.get("ignore_media_keys", False),
            dino_font=default_config.get("dino_font", "Bungee"),
            live_weather=default_config.get("show_weather", True),
            pixel_shift=default_config.get("pixel_shift", False),
            hourly_chime=default_config.get("hourly_chime", False) if idx == 0 else False,
            chime_preset=default_config.get("chime_preset", "acoustic_bell"),
            chime_volume=default_config.get("chime_volume", 45),
            custom_chime_path=default_config.get("custom_chime_path", ""),
            primary_font=default_config.get("primary_font", ""),
            character_type=default_config.get("character_type", "dino"),
            custom_character_image=default_config.get("custom_character_image", ""),
            target_screen=scr
        ))
    rc = 0
    try:
        rc = app.exec()
    finally:
        for clk in clocks:
            clk.anim_timer.stop()
            clk.sync_timer.stop()
            clk.deleteLater()
        app.processEvents()
        clocks.clear()
        app.processEvents()
    flush_idle_update_toast(config_path, default_config, idle_update_state)
    return rc


if __name__ == '__main__':
    sys.exit(main())


