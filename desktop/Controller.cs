using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Threading;
using Microsoft.Win32;

namespace StreamDesktop {
    partial class Controller {
        readonly Window window;
        readonly List<Television> tvs;
        Television selected;
        bool checking;
        bool dark;
        static readonly string ThemePath = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "StreamController", "light-mode");
        [System.Runtime.InteropServices.DllImport("dwmapi.dll")]
        static extern int DwmSetWindowAttribute(IntPtr handle, int attribute, ref int value, int size);

        void TitleBar() {
            var handle = new System.Windows.Interop.WindowInteropHelper(window).Handle;
            if (handle == IntPtr.Zero) return;
            int value = dark ? 1 : 0;
            if (DwmSetWindowAttribute(handle, 20, ref value, sizeof(int)) != 0)
                DwmSetWindowAttribute(handle, 19, ref value, sizeof(int));
        }

        void ApplyTheme(bool useDark) {
            dark = useDark;
            var colors = window.Resources;
            colors["Page"] = Color(dark ? "#0B1321" : "#F2F5FA");
            colors["CardFill"] = Color(dark ? "#172438" : "#FFFFFF");
            colors["Ink"] = Color(dark ? "#F0F5FF" : "#16243C");
            colors["Muted"] = Color(dark ? "#BACCE4" : "#536783");
            colors["ButtonInk"] = Color(dark ? "#EBF3FF" : "#23385A");
            colors["ButtonFill"] = Color(dark ? "#2A405D" : "#E9EFF8");
            colors["Outline"] = Color(dark ? "#48617F" : "#CED8E9");
            colors["Field"] = Color(dark ? "#0E1A2B" : "#FFFFFF");
            colors["IconInk"] = Color(dark ? "#91C4FF" : "#2159CE");
            colors["Danger"] = Color(dark ? "#FF9AAE" : "#B1324F");
            Get<CheckBox>("ThemeSwitch").IsChecked = dark;
            Get<CheckBox>("ThemeSwitch").ToolTip = dark ? "Switch to light mode" : "Switch to dark mode";
            TitleBar();
            History();
        }
        readonly DispatcherTimer timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        T Get<T>(string name) where T : class { return (T)window.FindName(name); }
        Button Btn(string name) { return Get<Button>(name); }
        TextBlock Label(string name) { return Get<TextBlock>(name); }
        TextBox Link { get { return Get<TextBox>("Link"); } }
        TextBox Address { get { return Get<TextBox>("Address"); } }
        static Brush Color(string value) { return (Brush)new BrushConverter().ConvertFromString(value); }

        [STAThread]
        public static int Main(string[] args) {
            try {
                var app = new Application();
                var ui = new Controller(args.Length > 0);
                if (args.Length > 0) {
                    if (args[0] != "--verify") return 2;
                    return ui.Verify(args[1]);
                }
                app.Run(ui.window);
                return 0;
            } catch (Exception ex) {
                if (args.Length == 0) MessageBox.Show(ex.Message, "Stream Controller");
                else File.WriteAllText("verification-error.txt", ex.ToString());
                return 1;
            }
        }

        Controller(bool test) {
            using (var stream = typeof(Controller).Assembly.GetManifestResourceStream("Controller.xaml"))
                window = (Window)XamlReader.Load(stream);
            using (var icon = typeof(Controller).Assembly.GetManifestResourceStream("StreamController.ico"))
                window.Icon = System.Windows.Media.Imaging.BitmapFrame.Create(icon,
                    System.Windows.Media.Imaging.BitmapCreateOptions.PreservePixelFormat,
                    System.Windows.Media.Imaging.BitmapCacheOption.OnLoad);
            using (var logo = typeof(Controller).Assembly.GetManifestResourceStream("StreamLogo.png"))
                Get<Image>("BrandLogo").Source = System.Windows.Media.Imaging.BitmapFrame.Create(logo,
                    System.Windows.Media.Imaging.BitmapCreateOptions.PreservePixelFormat,
                    System.Windows.Media.Imaging.BitmapCacheOption.OnLoad);
            tvs = test ? new List<Television>() : Store.Load();
            InitRemote();
            ApplyTheme(test || !File.Exists(ThemePath));
            window.SourceInitialized += (s,e) => TitleBar();
            RoutedEventHandler switchTheme = (s,e) => {
                ApplyTheme(Get<CheckBox>("ThemeSwitch").IsChecked == true);
                if (test) return;
                try {
                    Directory.CreateDirectory(Path.GetDirectoryName(ThemePath));
                    if (dark) File.Delete(ThemePath);
                    else File.WriteAllText(ThemePath, "light");
                } catch (Exception ex) {
                    Label("ConnectionInfo").Text = "Theme preference could not be saved: " + ex.Message;
                }
            };
            Get<CheckBox>("ThemeSwitch").Checked += switchTheme;
            Get<CheckBox>("ThemeSwitch").Unchecked += switchTheme;
            Btn("Find").Click += async (s,e) => await Find();
            Btn("Add").Click += async (s,e) => await Add();
            Address.KeyDown += async (s,e) => { if (e.Key == System.Windows.Input.Key.Enter) await Add(); };
            Link.TextChanged += (s,e) => { if (selected != null) selected.Draft = Link.Text; };
            Btn("Send").Click += async (s,e) => await Start(false);
            Btn("Paste").Click += async (s,e) => await Start(true);
            Btn("Choose").Click += (s,e) => {
                var path = Pick();
                if (path != null) { selected.Subtitle = path; Details(); }
            };
            Btn("Detach").Click += (s,e) => { selected.Subtitle = null; Details(); };
            Btn("Attach").Click += async (s,e) => {
                var path = Pick();
                if (path != null) await Command(selected, "subtitle", null, path, false);
            };
            foreach (string key in new [] { "Play", "Pause", "Stop" }) {
                Btn(key).Click += async (s,e) => await Command(selected, "control", null, null, false, key.ToLowerInvariant());
            }
            Btn("Clear").Click += (s,e) => {
                if (MessageBox.Show(window, "Clear playback history for " + selected.Name + " only?", "Clear history",
                    MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) != MessageBoxResult.Yes) return;
                selected.History.Clear(); Save(); History();
            };
            InitTimeline();
            int tick = 0;
            timer.Tick += async (s,e) => {
                if (checking || window.WindowState == WindowState.Minimized) return;
                checking = true;
                try { bool all = ++tick % 4 == 0; await Task.WhenAll(tvs.Where(t => all || t == selected).ToArray().Select(Check)); }
                finally { checking = false; }
            };
            if (!test) window.Loaded += async (s,e) => {
                Select(tvs.FirstOrDefault());
                timer.Start();
                await Find();
            };
        }

        void Save() {
            try { Store.Save(tvs); }
            catch (Exception ex) { Label("ConnectionInfo").Text = "Could not save history: " + ex.Message; }
        }

        async Task Find() {
            Btn("Find").IsEnabled = false;
            Label("SearchInfo").Text = "Searching your network…";
            var seen = new HashSet<string>();
            var pending = new List<Task>();
            try {
                foreach (var tv in tvs.ToArray()) pending.Add(Check(tv));
                await Receiver.Discover(ip => { if (seen.Add(ip)) pending.Add(Connect(ip, false)); });
                await Task.WhenAll(pending);
                Label("SearchInfo").Text = tvs.Any(t => t.Current != null) ? "" : "No TV found. Try adding its IP below.";
            } catch (Exception ex) { Label("SearchInfo").Text = ex.Message; }
            finally { Btn("Find").IsEnabled = true; }
        }

        async Task Add() {
            IPAddress ip;
            if (!IPAddress.TryParse(Address.Text.Trim(), out ip) || ip.AddressFamily != System.Net.Sockets.AddressFamily.InterNetwork) {
                Label("ConnectionInfo").Text = "Enter an IPv4 address."; return;
            }
            Btn("Add").IsEnabled = false;
            try { await Connect(ip.ToString(), true); }
            finally { Btn("Add").IsEnabled = true; }
        }

        async Task Connect(string ip, bool manual) {
            try {
                var info = await Receiver.Read(ip);
                var tv = tvs.FirstOrDefault(t => t.Id == info.id);
                if (tv == null) { tv = new Television { Id = info.id }; tvs.Add(tv); }
                tv.Name = info.name; tv.Address = ip; tv.Current = info;
                Save();
                if (manual || selected == null) Select(tv);
                else { Devices(); Details(); }
                Label("SearchInfo").Text = "";
                if (manual) { Address.Clear(); Label("ConnectionInfo").Text = "Connected to " + tv.Name; }
            } catch (Exception ex) {
                if (manual) Label("ConnectionInfo").Text = "Cannot connect. Check the IP and receiver. " + ex.Message;
            }
        }

        async Task Check(Television tv) {
            if (tv.Busy) return;
            int revision = ++tv.Revision;
            string ip = tv.Address;
            Status info = null;
            try { info = await Receiver.Read(ip); } catch (Exception) { }
            if (tv.Address != ip || tv.Busy || tv.Revision != revision) return;
            bool previous = tv.Current != null;
            tv.Current = info != null && info.id == tv.Id ? info : null;
            if (previous != (tv.Current != null)) Devices();
            if (tv == selected) Details();
        }

        double originalWidth, originalLeft;
        TvRemote remote;
        TaskCompletionSource<string> codeInput;
        bool RemoteVisible { get { return Get<ScrollViewer>("RemotePanel").Visibility == Visibility.Visible; } }

        void InitRemote() {
            Get<CheckBox>("ToggleRemote").Click += (s,e) => {
                if (RemoteVisible) HideRemote();
                else OpenRemote(false);
            };
            Btn("CloseRemote").Click += (s,e) => HideRemote();
            Btn("RetryRemote").Click += (s,e) => OpenRemote(false);
            Btn("NewRemote").Click += (s,e) => OpenRemote(true);
            Btn("ConfirmRemote").Click += (s,e) => SubmitCode();
            Get<TextBox>("RemoteCode").KeyDown += (s,e) => {
                if (e.Key == System.Windows.Input.Key.Enter) { e.Handled=true; SubmitCode(); }
            };
            var pad = Get<StackPanel>("RemoteKeys");
            pad.AddHandler(Button.ClickEvent, new RoutedEventHandler((s,e) => {
                var button = e.OriginalSource as ButtonBase;
                int code;
                if (button != null && remote != null && Int32.TryParse(button.Tag as string, out code))
                    remote.Key(code);
            }));
            var input = Get<TextBox>("TvText");
            var keyboard = Get<StackPanel>("KeyboardPanel");
            var extras = Get<StackPanel>("Extras");
            Btn("MoreKeys").Click += (s,e) => {
                bool show = !extras.IsVisible;
                extras.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
                Btn("MoreKeys").Content = show ? "Fewer controls" : "More · 123, channels, input";
                if (show) extras.BringIntoView();
            };
            Btn("ShowKeyboard").Click += (s,e) => {
                bool show = !keyboard.IsVisible;
                keyboard.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
                if (show) { input.Focus(); keyboard.BringIntoView(); }
                else input.Clear();
            };
            Btn("SendText").Click += (s,e) => {
                if (input.Text.Length == 0 || remote == null) return;
                if (remote.TypeText(input.Text)) {
                    input.Clear();
                    Label("TypingHint").Text = "Select a text field on the TV first.";
                } else Label("TypingHint").Text = "Text entry unavailable. Check TV keyboard support.";
                input.Focus();
            };
            InitMouse();
            pad.PreviewKeyDown += (s,e) => {
                if (input.IsKeyboardFocusWithin) {
                    if (e.Key == System.Windows.Input.Key.Enter) {
                        e.Handled=true;
                        if (!e.IsRepeat) Btn("SendText").RaiseEvent(new RoutedEventArgs(Button.ClickEvent,Btn("SendText")));
                    }
                    return;
                }
                int key;
                switch(e.Key) {
                    case System.Windows.Input.Key.Space: key=85; break;
                    case System.Windows.Input.Key.Up: key=19; break;
                    case System.Windows.Input.Key.Down: key=20; break;
                    case System.Windows.Input.Key.Left: key=21; break;
                    case System.Windows.Input.Key.Right: key=22; break;
                    case System.Windows.Input.Key.Enter: key=23; break;
                    case System.Windows.Input.Key.Back: key=4; break;
                    default: return;
                }
                e.Handled=true;
                if (remote != null && (!e.IsRepeat || key >= 19 && key <= 22)) remote.Key(key);
            };
            window.Closed += (s,e) => ReleaseRemote();
        }

        void SubmitCode() {
            string code = Get<TextBox>("RemoteCode").Text.Trim();
            if (!System.Text.RegularExpressions.Regex.IsMatch(code, "^[0-9A-Fa-f]{6}$")) {
                Label("RemoteStatus").Text = "Enter the six characters on the TV.";
                return;
            }
            if (codeInput != null) codeInput.TrySetResult(code);
        }

        void ReleaseRemote() {
            Get<TextBox>("TvText").Clear();
            Get<StackPanel>("KeyboardPanel").Visibility = Visibility.Collapsed;
            StopMouse();
            MouseHint("");
            var previous = remote;
            remote = null;
            if (codeInput != null) { codeInput.TrySetCanceled(); codeInput = null; }
            if (previous != null) previous.Dispose();
            Get<TextBox>("RemoteCode").Clear();
        }

        void HideRemote() {
            ReleaseRemote();
            Get<ScrollViewer>("RemotePanel").Visibility = Visibility.Collapsed;
            Get<CheckBox>("ToggleRemote").IsChecked = false;
            window.MinWidth = 810;
            if (originalWidth > 0 && window.WindowState == WindowState.Normal) {
                window.Width = originalWidth;
                window.Left = originalLeft;
            }
            originalWidth = 0;
        }

        void RemoteState(string status, bool connected, bool pairing, bool retry) {
            Label("RemoteStatus").Text = status;
            var pad = Get<StackPanel>("RemoteKeys");
            pad.IsEnabled = connected;
            pad.Opacity = connected ? 1 : .42;
            Get<StackPanel>("Pairing").Visibility = pairing ? Visibility.Visible : Visibility.Collapsed;
            bool migrate = connected && remote != null && remote.LegacyPairing;
            Btn("RetryRemote").Visibility = retry ? Visibility.Visible : Visibility.Collapsed;
            Get<StackPanel>("Reconnect").Visibility = retry || migrate ? Visibility.Visible : Visibility.Collapsed;
        }

        async void OpenRemote(bool forcePair) {
            if (selected == null) return;
            ReleaseRemote();
            if (!RemoteVisible && window.WindowState == WindowState.Normal) {
                originalWidth = window.Width;
                originalLeft = window.Left;
                var area = SystemParameters.WorkArea;
                window.MinWidth = Math.Min(1098,area.Width);
                window.Width = Math.Max(originalWidth,Math.Min(1320,area.Width));
                if (originalLeft >= area.Left && originalLeft < area.Right)
                    window.Left = Math.Max(area.Left,Math.Min(originalLeft,area.Right-window.Width));
            }
            Get<ScrollViewer>("RemotePanel").Visibility = Visibility.Visible;
            Get<CheckBox>("ToggleRemote").IsChecked = true;
            var tv = selected;
            var connection = remote = new TvRemote(tv);
            RemoteState("Connecting to " + tv.Name + "…", false,false,false);
            try {
                if (forcePair || !connection.Paired) {
                    await Task.Run((Action)connection.BeginPair);
                    if (remote != connection) return;
                    codeInput = new TaskCompletionSource<string>();
                    RemoteState("Enter the six characters shown on " + tv.Name + ".",false,true,false);
                    Get<TextBox>("RemoteCode").Focus();
                    string code = await codeInput.Task;
                    if (remote != connection) return;
                    Get<TextBox>("RemoteCode").Clear();
                    RemoteState("Pairing…",false,false,false);
                    await Task.Run(() => connection.Confirm(code));
                    if (remote != connection) return;
                }
                await Task.Run(() => connection.Listen(() => window.Dispatcher.InvokeAsync(() => {
                    if (remote != connection) return;
                    RemoteState("Connected to " + tv.Name,true,false,false);
                    Btn("RemoteOk").Focus();
                })));
            } catch (Exception ex) {
                if (remote != connection) return;
                RemoteState(ex is ArgumentException ? "Invalid code. Pair again." :
                    "Remote disconnected. Wake the TV, check Wi-Fi or pair again.",false,false,true);
            } finally {
                if (remote == connection) ReleaseRemote();
            }
        }

        void Select(Television tv) {
            bool reconnect = RemoteVisible && tv != selected;
            if (reconnect) ReleaseRemote();
            selected = tv;
            Get<CheckBox>("ToggleRemote").IsEnabled = tv != null;
            if (reconnect) OpenRemote(false);
            Link.Text = tv == null ? "" : tv.Draft;
            Get<ScrollViewer>("Scroll").ScrollToHome();
            Devices(); Details(); History();
            if (tv != null && window.IsLoaded) Refresh(tv);
        }

        async void Refresh(Television tv) { await Check(tv); }

        void Devices() {
            var panel = Get<StackPanel>("Devices");
            panel.Children.Clear();
            foreach (var tv in tvs) {
                var content = new StackPanel();
                content.Children.Add(new TextBlock { Text = tv.Name, Foreground = Brushes.White, FontSize = 15, TextWrapping = TextWrapping.Wrap });
                content.Children.Add(new TextBlock { Text = tv.Address + (tv.Current == null ? "   Offline" : "   Online"),
                    Foreground = Color(tv.Current == null ? "#C3CDE0" : "#85EFCE"), FontSize = 12, Margin = new Thickness(0,4,0,0) });
                var button = new Button { Content = content, Background = Color(tv == selected ? "#2458AE" : "#1C3353"),
                    Margin = new Thickness(0,0,0,8), Padding = new Thickness(9,11,9,11) };
                button.Click += (s,e) => Select(tv);
                panel.Children.Add(button);
            }
        }

        Slider timeBar;
        Television dragTv;
        string dragMedia;

        static string Clock(long milliseconds) {
            long seconds = Math.Max(0L,milliseconds) / 1000;
            return (seconds >= 3600 ? (seconds / 3600).ToString() + ":" : "") +
                (seconds / 60 % 60).ToString("00") + ":" + (seconds % 60).ToString("00");
        }

        void ShowTimes() {
            long ms = (long)timeBar.Value;
            Label("Elapsed").Text = Clock(ms);
            Label("Remaining").Text = "−" + Clock((long)timeBar.Maximum - ms);
        }

        void ShowTimeline(Television tv) {
            var s = tv == null ? null : tv.Current;
            bool visible = s != null && s.durationMs > 0 && !String.IsNullOrEmpty(s.media);
            Label("ProgressHint").Visibility = s != null && s.progressAccess == false
                ? Visibility.Visible : Visibility.Collapsed;
            Get<StackPanel>("Timeline").Visibility = visible ? Visibility.Visible : Visibility.Collapsed;
            if (dragTv != null) {
                if (visible && tv == dragTv && s.media == dragMedia && s.seekable && !tv.Busy) return;
                dragTv = null;
                timeBar.ReleaseMouseCapture();
            }
            if (!visible) return;
            timeBar.IsEnabled = s.seekable && !tv.Busy;
            timeBar.ToolTip = s.seekable ? "Click or drag to seek" : "Seeking unavailable";
            timeBar.Maximum = s.durationMs;
            timeBar.Value = s.positionMs;
            ShowTimes();
        }

        void PreviewSeek(double x) {
            double fraction = (x - 6) / Math.Max(1,timeBar.ActualWidth - 12);
            timeBar.Value = Math.Max(0,Math.Min(1,fraction)) * timeBar.Maximum;
            ShowTimes();
        }

        void InitTimeline() {
            timeBar = Get<Slider>("TimeBar");
            timeBar.PreviewMouseLeftButtonDown += (s,e) => {
                e.Handled=true;
                if (selected == null || selected.Current == null || !timeBar.IsEnabled) return;
                timeBar.Focus();
                if (!timeBar.CaptureMouse()) return;
                dragTv = selected;
                dragMedia = selected.Current.media;
                PreviewSeek(e.GetPosition(timeBar).X);
            };
            timeBar.PreviewMouseMove += (s,e) => {
                if (dragTv != null && timeBar.IsMouseCaptured) PreviewSeek(e.GetPosition(timeBar).X);
            };
            timeBar.PreviewMouseLeftButtonUp += async (s,e) => {
                if (dragTv == null) return;
                e.Handled=true;
                var tv = dragTv;
                var media = dragMedia;
                PreviewSeek(e.GetPosition(timeBar).X);
                dragTv = null;
                timeBar.ReleaseMouseCapture();
                await SeekTo(tv,media,(long)timeBar.Value);
            };
            timeBar.LostMouseCapture += (s,e) => { dragTv = null; };
            timeBar.PreviewKeyDown += async (s,e) => {
                var tv = selected;
                if (tv == null || tv.Current == null || !timeBar.IsEnabled) return;
                long target = (long)timeBar.Value;
                switch (e.Key) {
                    case System.Windows.Input.Key.Left: target -= 5000; break;
                    case System.Windows.Input.Key.Right: target += 5000; break;
                    case System.Windows.Input.Key.Home: target = 0; break;
                    case System.Windows.Input.Key.End: target = tv.Current.durationMs; break;
                    default: return;
                }
                e.Handled = true;
                await SeekTo(tv,tv.Current.media,Math.Max(0,Math.Min(target,tv.Current.durationMs)));
            };
        }

        async Task SeekTo(Television tv,string media,long position) {
            if (tv != selected || tv.Busy || tv.Current == null || tv.Current.media != media) return;
            tv.Revision++;
            tv.Busy = true;
            tv.Current.positionMs = position;
            ShowTimes();
            try {
                await Receiver.Seek(tv,media,position);
                tv.Feedback = "";
            } catch (Exception e) {
                tv.Feedback = "Could not seek: " + e.Message;
            } finally { tv.Busy = false; }
            await Check(tv);
        }

        void Details() {
            var tv = selected;
            ShowTimeline(tv);
            bool ready = tv != null && !tv.Busy && tv.Current != null;
            foreach (var name in new [] { "Play","Pause","Stop","Send","Paste","Attach" }) Btn(name).IsEnabled = ready;
            Link.IsEnabled = Btn("Choose").IsEnabled = tv != null && !tv.Busy;
            Btn("Detach").Visibility = tv == null || tv.Subtitle == null ? Visibility.Collapsed : Visibility.Visible;
            Label("Filename").Text = tv == null || tv.Subtitle == null ? "No subtitle selected" : Path.GetFileName(tv.Subtitle);
            Label("Selected").Text = tv == null ? "Select a TV" : tv.Name;
            Label("Status").Text = tv == null ? "Choose a receiver from the sidebar." :
                tv.Current == null ? "Offline  ·  Start the receiver or find TVs again." : tv.Current.Caption;
            Label("Message").Text = tv == null ? "" : tv.Feedback;
            Label("Message").Visibility = String.IsNullOrEmpty(Label("Message").Text) ? Visibility.Collapsed : Visibility.Visible;
        }

        string Pick() {
            var dialog = new OpenFileDialog { Filter = "SubRip subtitles (*.srt)|*.srt", CheckFileExists = true };
            return dialog.ShowDialog(window) == true ? dialog.FileName : null;
        }

        async Task Start(bool paste) {
            if (paste) {
                try {
                    string text = Clipboard.GetText().Trim();
                    Uri value;
                    if (!Uri.TryCreate(text, UriKind.Absolute, out value) || (value.Scheme != "https" && value.Scheme != "http") || text.Any(Char.IsWhiteSpace))
                        throw new ArgumentException();
                    Link.Text = text;
                } catch { selected.Feedback = "Copy a video link first."; Details(); return; }
            }
            await Command(selected, "play", Link.Text.Trim(), selected.Subtitle, false);
        }

        async Task Command(Television tv, string action, string link, string file, bool resume, string control = null) {
            if (tv == null || tv.Busy) return;
            tv.Revision++; tv.Busy = true; tv.Feedback = "Sending…"; Details();
            try {
                tv.Feedback = await Receiver.Send(tv, action, link, file, resume, control);
                if (resume) {
                    tv.Draft = link; tv.Subtitle = null;
                    if (selected == tv) Link.Text = link;
                }
                if (link != null) Save();
            } catch (Exception ex) { tv.Feedback = "Could not send: " + ex.Message; }
            finally {
                tv.Busy = false;
                if (selected == tv) { Details(); History(); }
            }
            await Check(tv);
        }

        void History() {
            var panel = Get<StackPanel>("History");
            panel.Children.Clear();
            var tv = selected;
            Btn("Clear").IsEnabled = tv != null && tv.History.Count > 0;
            if (tv == null || tv.History.Count == 0) {
                panel.Children.Add(new TextBlock { Text = "Played links will appear here for this TV.", Foreground = (Brush)window.Resources["Muted"], Margin = new Thickness(0,12,0,4) });
                return;
            }
            foreach (var link in tv.History) {
                var uri = new Uri(link);
                var row = new DockPanel { Margin = new Thickness(0,14,0,4) };
                var remove = new Button { Content = "Remove", Padding = new Thickness(9,7,0,7), Foreground = (Brush)window.Resources["Danger"], Background = Brushes.Transparent };
                remove.Click += (s,e) => { tv.History.Remove(link); Save(); History(); };
                var again = new Button { Content = "▶  Play again", Padding = new Thickness(12,7,12,7), ToolTip = "Resume at VLC's saved position when available" };
                again.Click += async (s,e) => await Command(tv,"play",link,null,true);
                DockPanel.SetDock(remove, Dock.Right); DockPanel.SetDock(again, Dock.Right);
                row.Children.Add(remove); row.Children.Add(again);
                var info = new StackPanel { Margin = new Thickness(0,0,12,0) };
                string title = Uri.UnescapeDataString(Path.GetFileName(uri.AbsolutePath));
                info.Children.Add(new TextBlock { Text = String.IsNullOrEmpty(title) ? uri.Host : title, FontWeight = FontWeights.SemiBold, TextTrimming = TextTrimming.CharacterEllipsis });
                info.Children.Add(new TextBlock { Text = uri.Host + uri.AbsolutePath, Foreground = (Brush)window.Resources["Muted"], FontSize = 12, TextTrimming = TextTrimming.CharacterEllipsis });
                row.Children.Add(info); panel.Children.Add(row);
            }
        }

        int Verify(string path) {
            tvs.Add(new Television { Id="one", Name="Living room", Address="192.168.1.24", Current=new Status { state="playing", title="Coastline.mp4", media="preview", positionMs=1325000, durationMs=5870000, seekable=true } });
            tvs.Add(new Television { Id="two", Name="Bedroom", Address="192.168.1.26", Current=new Status { state="paused", title="Studio.mp4" } });
            tvs[0].Remember("https://example.org/Coastline.mp4");
            tvs[0].Remember("https://example.org/Coastline.mp4");
            Select(tvs[0]); Link.Text = "https://example.org/Coastline.mp4";
            Select(tvs[1]);
            if (Link.Text != "" || tvs[1].History.Count != 0 || !Label("Status").Text.Contains("Studio")) return 3;
            Select(tvs[0]);
            if (Link.Text != tvs[0].History.Single() || !Label("Status").Text.Contains("Coastline")) return 4;
            Get<ScrollViewer>("RemotePanel").Visibility = Visibility.Visible;
            Get<CheckBox>("ToggleRemote").IsChecked = true;
            RemoteState("Connected to Living room",true,false,false);
            Render(path);
            Get<CheckBox>("ThemeSwitch").IsChecked = !dark;
            if (dark || selected != tvs[0] || Link.Text != tvs[0].History.Single()) return 5;
            Render(Path.ChangeExtension(path, "light.png"));
            Get<CheckBox>("ThemeSwitch").IsChecked = !dark;
            return dark ? 0 : 6;
        }

        void Render(string path) {
            var root = (FrameworkElement)window.Content;
            root.Measure(new Size(1330,780)); root.Arrange(new Rect(0,0,1330,780)); root.UpdateLayout();
            var frame = new System.Windows.Media.Imaging.RenderTargetBitmap(1330,780,96,96,PixelFormats.Pbgra32);
            frame.Render(root);
            var png = new System.Windows.Media.Imaging.PngBitmapEncoder();
            png.Frames.Add(System.Windows.Media.Imaging.BitmapFrame.Create(frame));
            using (var output = File.Create(path)) png.Save(output);
        }
    }
}
