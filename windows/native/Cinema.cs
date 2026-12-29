using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using Row = System.Collections.Generic.Dictionary<string,object>;

// Standalone native playback window. Video can stay on a second monitor while reading.
internal sealed class Cinema : Window {
    static Cinema current;
    readonly MediaElement film = new MediaElement { LoadedBehavior = MediaState.Manual, UnloadedBehavior = MediaState.Manual,
        Stretch = Stretch.Uniform, ScrubbingEnabled = true };
    readonly TextBlock clock = new TextBlock { VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(12,0,4,0) };
    readonly TextBlock status = new TextBlock { Text = "正在载入…", FontSize = 17, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
    readonly Button play = ActionButton("暂停");
    static ControlTemplate sliderStyle;
    static Slider MediaSlider(string label, double value, double step) {
        if (sliderStyle == null) {
            using (var source = typeof(Cinema).Assembly.GetManifestResourceStream("StarReader.Slider.xaml")) {
                sliderStyle = (ControlTemplate)System.Windows.Markup.XamlReader.Load(source);
            }
        }
        var control = new Slider { Value = value, Maximum = 1, SmallChange = step, LargeChange = step * 2,
            IsMoveToPointEnabled = true, Cursor = Cursors.Hand, Template = sliderStyle, FocusVisualStyle = null,
            VerticalAlignment = VerticalAlignment.Center };
        System.Windows.Automation.AutomationProperties.SetName(control, label);
        return control;
    }
    readonly Slider bar = MediaSlider("播放进度",0,5);
    readonly DispatcherTimer timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(350) };
    readonly string id;
    readonly int chapter;
    bool paused, ready, ended, dragging, fullscreen;
    double rate;
    WindowState previous;
    DateTime last;
    static Button ActionButton(string title) {
        return new Button { Content = title, FontSize = 14, Padding = new Thickness(15,7,15,7), Margin = new Thickness(0,0,9,0),
            Background = new SolidColorBrush(Color.FromRgb(64,57,91)), BorderThickness = new Thickness(0),
            Foreground = Brushes.White, Cursor = Cursors.Hand, Focusable = false };
    }
    static string Time(double seconds) {
        return TimeSpan.FromSeconds(Math.Max(0,seconds)).ToString(seconds >= 3600 ? @"h\:mm\:ss" : @"mm\:ss");
    }
    double Length { get { return film.NaturalDuration.HasTimeSpan ? film.NaturalDuration.TimeSpan.TotalSeconds : 0; } }
    void Progress() {
        if (id.Length == 0 || !ready || Length <= 0) return;
        NativeServices.Event("position",new { id = id, chapter = chapter, ended = ended,
            offset = (long)film.Position.TotalMilliseconds, duration = (long)(Length * 1000) });
        last = DateTime.UtcNow;
    }
    void Toggle() {
        if (!ready) return;
        paused = !paused;
        if (paused) { film.Pause(); Progress(); }
        else film.Play();
        play.Content = paused ? "继续" : "暂停";
    }
    void Full() {
        if (!fullscreen) {
            previous = WindowState; WindowState = WindowState.Normal;
            WindowStyle = WindowStyle.None; WindowState = WindowState.Maximized;
        } else {
            WindowStyle = WindowStyle.SingleBorderWindow; WindowState = previous;
        }
        fullscreen = !fullscreen;
    }
    Cinema(Row row) {
        var title = NativeServices.Text(row,"title");
        Title = "星阅  ·  " + title;
        id = NativeServices.Text(row,"id");
        chapter = (int)NativeServices.Number(row,"chapter");
        rate = Math.Max(.5, Math.Min(3, NativeServices.Number(row,"rate",1)));
        Width = 920; Height = NativeServices.Flag(row,"sound") ? 330 : 600; MinWidth = 660; MinHeight = 245;
        Background = new SolidColorBrush(Color.FromRgb(24,22,37)); Foreground = Brushes.White;
        FontFamily = new FontFamily("Microsoft YaHei UI"); FontSize = 14;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        var root = new DockPanel();
        var bottom = new StackPanel { Margin = new Thickness(20,8,20,16) };
        DockPanel.SetDock(bottom,Dock.Bottom); root.Children.Add(bottom);
        var controls = new DockPanel();
        var full = ActionButton("全屏");
        var back = ActionButton("−10 秒");
        var forward = ActionButton("+10 秒");
        var speeds = new ComboBox { Margin = new Thickness(8,0,4,0), Width = 78, VerticalContentAlignment = VerticalAlignment.Center };
        foreach (var n in new [] {.75,1,1.25,1.5,2}) {
            speeds.Items.Add(n.ToString(CultureInfo.InvariantCulture) + " ×");
            if (Math.Abs(n-rate) < .01) speeds.SelectedIndex = speeds.Items.Count-1;
        }
        speeds.SelectionChanged += (s,e) => {
            if (speeds.SelectedIndex >= 0) { rate = new [] {.75,1,1.25,1.5,2}[speeds.SelectedIndex]; film.SpeedRatio = rate; }
        };
        bar.IsEnabled = false;
        var volume = MediaSlider("音量",.75,.05);
        volume.Width = 100;
        volume.Margin = new Thickness(7,0,0,0);
        volume.ValueChanged += (s,e) => film.Volume = volume.Value;
        film.Volume = volume.Value;
        foreach (var c in new Control[] { play, back, forward, full, speeds, volume }) controls.Children.Add(c);
        controls.Children.Add(clock); bottom.Children.Add(bar); bottom.Children.Add(controls);
        var stage = new Grid();
        stage.Children.Add(film); stage.Children.Add(status); root.Children.Add(stage); Content = root;
        play.Click += (s,e) => Toggle();
        full.Click += (s,e) => Full();
        back.Click += (s,e) => Seek(film.Position.TotalSeconds - 10);
        forward.Click += (s,e) => Seek(film.Position.TotalSeconds + 10);
        bar.PreviewMouseLeftButtonDown += (s,e) => dragging = true;
        bar.AddHandler(Mouse.PreviewMouseUpEvent, new MouseButtonEventHandler((s,e) => {
            if (dragging) { dragging = false; Seek(bar.Value); }
        }),true);
        bar.LostMouseCapture += (s,e) => { if (dragging) { dragging = false; Seek(bar.Value); } };
        stage.MouseLeftButtonDown += (s,e) => { if (e.ClickCount == 2) Full(); };
        PreviewKeyDown += (s,e) => {
            if (e.Key == Key.Escape && fullscreen) Full();
            else if (e.Key == Key.F11) Full();
            else if (e.Key == Key.Space) Toggle();
            else if (volume.IsKeyboardFocusWithin) return;
            else if (bar.IsKeyboardFocusWithin && (e.Key == Key.Home || e.Key == Key.End)) Seek(e.Key == Key.Home ? 0 : Length);
            else if (bar.IsKeyboardFocusWithin && (e.Key == Key.Up || e.Key == Key.Down || e.Key == Key.PageUp || e.Key == Key.PageDown))
                Seek(film.Position.TotalSeconds + (e.Key == Key.Up ? 5 : e.Key == Key.Down ? -5 : e.Key == Key.PageUp ? 10 : -10));
            else if (e.Key == Key.Left || e.Key == Key.Right) Seek(film.Position.TotalSeconds+(e.Key==Key.Left?-10:10));
            else return;
            e.Handled = true;
        };
        timer.Tick += (s,e) => {
            if (!ready) return;
            if (Length > 0) { bar.IsEnabled = true; bar.Maximum = Length; if (!dragging) bar.Value = film.Position.TotalSeconds; }
            clock.Text = Time(film.Position.TotalSeconds) + " / " + Time(Length);
            if (!paused && (DateTime.UtcNow-last).TotalSeconds >= 5) Progress();
        };
        film.MediaOpened += (s,e) => {
            ready = true; film.SpeedRatio = rate;
            Seek(NativeServices.Number(row,"offset")/1000);
            status.Text = film.HasVideo ? "" : "♫    " + title;
            timer.Start();
        };
        film.MediaFailed += (s,e) => {
            ready = false; bar.IsEnabled = false; timer.Stop();
            status.Text = "无法播放，请检查文件、地址或 Windows 媒体组件。";
        };
        film.MediaEnded += (s,e) => { ended = true; Close(); };
        Closed += (s,e) => { timer.Stop(); Progress(); film.Close(); if (current == this) current = null; };
        film.Source = new Uri(NativeServices.Text(row,"uri"),UriKind.Absolute);
        film.Play();
    }
    void Seek(double seconds) {
        if (!ready || Length <= 0) return;
        film.Position = TimeSpan.FromSeconds(Math.Max(0,Math.Min(Length,seconds)));
    }
    internal static void Show(Row row) {
        CloseWindow();
        current = new Cinema(row);
        current.Show();
    }
    internal static void CloseWindow() { if (current != null) current.Close(); }
}
