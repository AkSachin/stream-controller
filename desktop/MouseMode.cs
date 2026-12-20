using System;
using System.Runtime.InteropServices;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Threading;

namespace StreamDesktop {
    partial class Controller {
        [StructLayout(LayoutKind.Sequential)]
        struct ScreenPoint { public int X, Y; }
        [DllImport("user32.dll")] static extern bool GetCursorPos(out ScreenPoint position);
        [DllImport("user32.dll")] static extern bool SetCursorPos(int x, int y);

        MouseConnection mouseLink;
        Border mouseSurface;
        readonly DispatcherTimer mouseClock = new DispatcherTimer(DispatcherPriority.Input) { Interval = TimeSpan.FromMilliseconds(12) };
        ScreenPoint previousPosition;
        int pointerX, pointerY;
        bool controlling;
        readonly DispatcherTimer wheelClock = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(105) };
        int wheelRemainder, wheelSteps;
        bool horizontalWheel;
        readonly System.Diagnostics.Stopwatch lastWheel = new System.Diagnostics.Stopwatch();

        void InitMouse() {
            mouseSurface = Get<Border>("MouseSurface");
            Btn("PcMouse").Click += (s,e) => {
                if (mouseLink == null) StartMouse();
                else StopMouse();
            };
            window.Deactivated += (s,e) => { if (controlling) StopMouse(); };
            window.PreviewKeyDown += (s,e) => {
                if (mouseLink != null && e.Key == Key.Escape) {
                    e.Handled = true;
                    StopMouse();
                }
            };
            mouseSurface.LostMouseCapture += (s,e) => { if (controlling) StopMouse(); };
            mouseClock.Tick += (s,e) => MoveMouse();
            mouseSurface.MouseDown += (s,e) => {
                e.Handled = true;
                if (!controlling) return;
                ResetWheel();
                if (e.ChangedButton == MouseButton.Right && remote != null) remote.Key(4);
                if (e.ChangedButton == MouseButton.Left) SendMouse(2);
                if (e.ChangedButton == MouseButton.Middle) StopMouse();
            };
            mouseSurface.MouseLeftButtonUp += (s,e) => { e.Handled=true; SendMouse(3); };
            // Handle the preview event before the side panel's ScrollViewer can consume it.
            window.PreviewMouseWheel += (s,e) => {
                if (!controlling || remote == null || e.Delta == 0) return;
                e.Handled = true;
                Wheel(e.Delta, (Keyboard.Modifiers & ModifierKeys.Shift) != 0);
            };
            wheelClock.Tick += (s,e) => {
                if (wheelSteps == 0) wheelClock.Stop();
                else StepWheel();
            };
        }

        void Wheel(int delta, bool horizontal) {
            // Route wheel notches through the same paired channel as the physical D-pad.
            // TV lists are focus driven. ScrollForward on a hovered row can mean Right.
            if (horizontal != horizontalWheel || lastWheel.ElapsedMilliseconds > 350 ||
                (wheelSteps + wheelRemainder) * delta < 0) {
                ResetWheel();
            }
            horizontalWheel = horizontal;
            lastWheel.Restart();
            wheelRemainder += delta;
            wheelSteps = Math.Max(-4, Math.Min(4, wheelSteps + wheelRemainder / 120));
            wheelRemainder %= 120;
            if (wheelSteps != 0 && !wheelClock.IsEnabled) {
                StepWheel();
                wheelClock.Start();
            }
        }

        void StepWheel() {
            if (!controlling || remote == null) { ResetWheel(); return; }
            int direction = Math.Sign(wheelSteps);
            remote.Key(horizontalWheel ? (direction > 0 ? 21 : 22) : (direction > 0 ? 19 : 20));
            wheelSteps -= direction;
        }

        void ResetWheel() {
            wheelClock.Stop();
            wheelSteps = wheelRemainder = 0;
        }

        void MouseHint(string value) {
            Label("MouseStatus").Text = value;
            Label("MouseStatus").Visibility = value.Length == 0 ? Visibility.Collapsed : Visibility.Visible;
        }

        async void StartMouse() {
            if (selected == null || remote == null) return;
            var link = mouseLink = new MouseConnection(remote, selected.Address);
            Btn("PcMouse").Content = "Cancel";
            MouseHint("Connecting… For first use, open the receiver on the TV.");
            string failure = "Open the TV receiver and enable Stream Controller PC mouse in Accessibility. Then try Mouse again.";
            try {
                await Task.Run(() => link.Run(
                    code => window.Dispatcher.InvokeAsync(() => {
                        if (link == mouseLink)
                            MouseHint("Only approve this PC on the TV if both codes match: " + code);
                    }),
                    () => window.Dispatcher.InvokeAsync(() => {
                        if (link != mouseLink) return;
                        if (!window.IsActive || !GetCursorPos(out previousPosition)) { StopMouse(); return; }
                        mouseSurface.Visibility = Visibility.Visible;
                        mouseSurface.UpdateLayout();
                        mouseSurface.Focus();
                        if (!mouseSurface.CaptureMouse()) { StopMouse(); return; }
                        controlling = true;
                        pointerX = pointerY = 32768;
                        var center = mouseSurface.PointToScreen(new Point(mouseSurface.ActualWidth/2,mouseSurface.ActualHeight/2));
                        if (!SetCursorPos((int)center.X,(int)center.Y)) { StopMouse(); return; }
                        link.Queue(1,pointerX,pointerY);
                        mouseClock.Start();
                    })));
            } catch (System.Security.Authentication.AuthenticationException) {
                failure = "Mouse approval failed. Open the receiver on the TV and compare the codes again.";
            } catch (Exception) {
                if (controlling) failure = "Mouse disconnected. Select Mouse to reconnect.";
            } finally {
                if (link == mouseLink) {
                    StopMouse();
                    MouseHint(failure);
                }
            }
        }

        void MoveMouse() {
            if (!controlling || mouseLink == null) return;
            ScreenPoint p;
            if (!window.IsActive || !mouseSurface.IsMouseCaptured || !GetCursorPos(out p)) { StopMouse(); return; }
            var center = mouseSurface.PointToScreen(new Point(mouseSurface.ActualWidth/2,mouseSurface.ActualHeight/2));
            int dx = p.X - (int)center.X, dy = p.Y - (int)center.Y;
            if (dx == 0 && dy == 0) return;
            if (!SetCursorPos((int)center.X,(int)center.Y)) { StopMouse(); return; }
            pointerX = Math.Max(0,Math.Min(65535,pointerX+dx*48));
            pointerY = Math.Max(0,Math.Min(65535,pointerY+dy*85));
            mouseLink.Queue(1,pointerX,pointerY);
        }

        void SendMouse(int action) {
            MoveMouse();
            if (controlling && mouseLink != null) mouseLink.Queue(action,pointerX,pointerY);
        }

        void StopMouse() {
            var link = mouseLink;
            if (link == null) return;
            mouseLink = null;
            mouseClock.Stop();
            ResetWheel();
            bool restore = controlling;
            controlling = false;
            mouseSurface.ReleaseMouseCapture();
            mouseSurface.Visibility = Visibility.Collapsed;
            if (restore) SetCursorPos(previousPosition.X,previousPosition.Y);
            Btn("PcMouse").Content = "Mouse";
            MouseHint("");
            link.Dispose();
            if (window.IsActive && RemoteVisible) Btn("RemoteOk").Focus();
        }
    }
}
