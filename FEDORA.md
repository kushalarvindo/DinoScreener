# Dinoscreener for Fedora KDE

Extract the Linux archive and open a terminal in the extracted folder. The Fedora launcher runs with Fedora's Python and Qt and installs per-user.

```sh
sudo dnf install python3-pyqt6 swayidle
python3 install-linux.py
```

Open **Dinoscreener** in Applications. The launcher’s **Start Screensaver** action opens the clock directly.

## Starting after inactivity

In **Behavior → Start after inactivity**, choose **5, 10, 15, or 30 minutes** and click **Apply**. **Off** is the default. Choose a delay shorter than Plasma’s screen-off and lock timers if you want to see the clock before the display goes dark. Plasma continues to handle locking and suspend.

The timer uses KWin’s Wayland idle notifications through `swayidle`. It skips a launch when another Dinoscreener window is open, playback has inhibited display changes, the session is inactive or locked, or the computer is preparing to sleep. Choosing **Off** and applying stops the timer and disables it at future logins.

## Live check

Apply a delay and close Settings and Studio. In an unlocked Plasma Wayland session, run:

```sh
systemctl --user is-active dinoscreener-idle.service
systemctl --user kill --signal=SIGUSR1 --kill-whom=main dinoscreener-idle.service
```

The first command should print `active`. The second triggers the idle event immediately. Dismiss the clock normally. To inspect logs:

```sh
journalctl --user -u dinoscreener-idle.service -b
```
