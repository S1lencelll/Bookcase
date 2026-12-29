// Windows 10/11 desktop services. The parent talks to this process through its private
// inherited handles, never command-line secrets, a socket, the registry, or a web server.
using System;
using System.Collections;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Speech.Synthesis;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows;
using System.Windows.Media;
using System.Windows.Threading;
using Row = System.Collections.Generic.Dictionary<string, object>;

internal static class NativeServices {
    [System.Runtime.InteropServices.DllImport("winmm.dll", ExactSpelling = true)]
    static extern uint waveOutGetNumDevs();
    static Dispatcher ui;
    static StreamWriter output;
    static readonly JavaScriptSerializer json = new JavaScriptSerializer { MaxJsonLength = 16 * 1024 * 1024 };
    internal static string Text(Row r, string k) {
        return r.ContainsKey(k) ? Convert.ToString(r[k], CultureInfo.InvariantCulture) : "";
    }
    internal static double Number(Row r, string k, double fallback = 0) {
        double value;
        return Double.TryParse(Text(r,k), NumberStyles.Float, CultureInfo.InvariantCulture, out value)
            && !Double.IsNaN(value) && !Double.IsInfinity(value) ? value : fallback;
    }
    internal static bool Flag(Row r,string k) { return r.ContainsKey(k) && r[k] is bool && (bool)r[k]; }
    internal static void Write(object row) {
        try { output.WriteLine(json.Serialize(row)); }
        catch (IOException) { ui.BeginInvokeShutdown(DispatcherPriority.Send); }
    }
    public static void Event(string name, object data) { Write(new { ev = name, data = data }); }
    public static void Error(string message) { Event("error",new { message = message }); }
    static void Handle(string line) {
        string id = "";
        try {
            var msg = json.Deserialize<Row>(line);
            id = Text(msg,"id");
            var data = (Row)msg["data"];
            var action = Text(msg,"action");
            object result = new {};
            switch (action) {
                case "protect":
                    result = new { value = Convert.ToBase64String(ProtectedData.Protect(
                        Encoding.UTF8.GetBytes(Text(data,"value")),null,DataProtectionScope.CurrentUser)) };
                    break;
                case "unprotect":
                    result = new { value = Encoding.UTF8.GetString(ProtectedData.Unprotect(
                        Convert.FromBase64String(Text(data,"value")),null,DataProtectionScope.CurrentUser)) };
                    break;
                case "voices": result = Voice.List(); break;
                case "speak": Voice.Start(data); break;
                case "pauseSpeech": Voice.Pause(Flag(data,"paused")); break;
                case "stopSpeech": Voice.Stop(); break;
                case "studio":
                    // WPF may accept Play() with no output device and never advance its clock.
                    var op = Text(data, "op");
                    if (op == "outputs") result = new { count = waveOutGetNumDevs() };
                    else if ((op == "play" || op == "resume") && waveOutGetNumDevs() == 0)
                        result = new { error = "Windows 未检测到可用的音频输出，请连接耳机或扬声器后重试" };
                    else result = Music.Command(data);
                    break;
                case "media": Cinema.Show(data); break;
                case "ping": result = new { ok = true }; break;
                default: throw new ArgumentException();
            }
            Write(new { id = id, data = result });
        } catch (Exception e) {
            var message = e is CryptographicException ? "Windows 无法访问当前用户的凭据，请重新登录" :
                e is InvalidOperationException ? "当前系统没有可用的语音或媒体组件" : "Windows 服务未能完成此操作";
            Write(new { id = id, data = new { error = message } });
        }
    }
    [STAThread]
    static void Main() {
        ui = Dispatcher.CurrentDispatcher;
        output = new StreamWriter(Console.OpenStandardOutput(),new UTF8Encoding(false)) { AutoFlush = true };
        var thread = new Thread(() => {
            try {
                using (var input = new StreamReader(Console.OpenStandardInput(),Encoding.UTF8)) {
                    while (true) {
                        var line = input.ReadLine();
                        if (line == null) break;
                        ui.Invoke(new Action(() => Handle(line)));
                    }
                }
            } catch (Exception) { }
            finally { if (!ui.HasShutdownStarted) ui.BeginInvokeShutdown(DispatcherPriority.Background); }
        }) { IsBackground = true };
        ui.UnhandledException += (s,e) => {
            e.Handled = true;
            Error("Windows 播放服务暂时不可用，请重新打开内容");
        };
        thread.Start();
        Dispatcher.Run();
        Voice.Stop();
        Music.StopAll();
        Cinema.CloseWindow();
    }
}

internal static class Voice {
    static SpeechSynthesizer engine;
    static Queue<Row> rows;
    static string session;
    static bool paused, waiting;
    static DispatcherTimer delay;
    internal static object List() {
        using (var synth = new SpeechSynthesizer()) {
            return new { items = synth.GetInstalledVoices().Where(v => v.Enabled).Select(v =>
                new { id = v.VoiceInfo.Name, name = v.VoiceInfo.Name, language = v.VoiceInfo.Culture.Name }).ToArray() };
        }
    }
    internal static void Stop() {
        if (delay != null) { delay.Stop(); delay = null; }
        var old = engine; engine = null;
        if (old != null) { old.SpeakAsyncCancelAll(); old.Dispose(); }
        paused = waiting = false;
    }
    internal static void Start(Row data) {
        Stop();
        var me = new SpeechSynthesizer();
        engine = me;
        try {
            session = NativeServices.Text(data,"session");
            rows = new Queue<Row>(((IEnumerable)data["segments"]).Cast<Row>());
            string defaultVoice = me.GetInstalledVoices().Where(v => v.Enabled && v.VoiceInfo.Culture.TwoLetterISOLanguageName == "zh")
                .Select(v => v.VoiceInfo.Name).FirstOrDefault() ?? me.Voice.Name;
            var dispatcher = Dispatcher.CurrentDispatcher;
            int gap = 0;
            Action next = () => {
                if (engine != me) return;
                if (paused) { waiting = true; return; }
                if (rows.Count == 0) {
                    NativeServices.Event("speech",new { session = session, ended = true });
                    Stop(); return;
                }
                var row = rows.Dequeue();
                gap = Math.Min(1500, Math.Max(0,(int)NativeServices.Number(row,"pause")));
                string name = NativeServices.Text(row,"voice");
                try { me.SelectVoice(String.IsNullOrEmpty(name) ? defaultVoice : name); }
                catch (ArgumentException) { me.SelectVoice(defaultVoice); }
                me.Rate = Math.Max(-10,Math.Min(10,(int)Math.Round(Math.Log(Math.Max(.35, NativeServices.Number(row,"rate",1)),1.13))));
                NativeServices.Event("speech",new { session = session, offset = (int)NativeServices.Number(row,"offset") });
                int pitch = Math.Min(40, Math.Max(-30,(int)Math.Round((NativeServices.Number(row,"pitch",1)-1)*100)));
                var plain = NativeServices.Text(row,"text");
                if (pitch == 0) me.SpeakAsync(plain);
                else {
                    var text = System.Security.SecurityElement.Escape(plain);
                    string xml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='" +
                        me.Voice.Culture.Name + "'><prosody pitch='" + (pitch > 0 ? "+" : "") + pitch + "%'>" +
                        text + "</prosody></speak>";
                    me.SpeakSsmlAsync(xml);
                }
            };
            me.SpeakCompleted += (s,e) => dispatcher.BeginInvoke(new Action(() => {
                if (engine != me || e.Cancelled) return;
                if (e.Error != null) {
                    NativeServices.Event("speechFailed", new { session = session }); Stop(); return;
                }
                delay = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(Math.Max(1,gap)) };
                delay.Tick += (t,ignored) => {
                    ((DispatcherTimer)t).Stop(); delay = null;
                    try { next(); } catch { NativeServices.Event("speechFailed",new { session = session }); Stop(); }
                };
                delay.Start();
            }));
            next();
        } catch { Stop(); throw; }
    }
    internal static void Pause(bool value) {
        if (engine == null || paused == value) return;
        paused = value;
        if (paused) engine.Pause();
        else {
            engine.Resume();
            if (waiting && delay == null) {
                waiting = false;
                // A pause arrived in the gap after a sentence. Resume at the next row.
                engine.SpeakAsync(" ");
            }
        }
    }
}

internal sealed class Music {
    static readonly Dictionary<string, Music> tracks = new Dictionary<string, Music>();
    readonly MediaPlayer player = new MediaPlayer();
    string key;
    bool loop;
    bool playing;
    static void Release(string channel) {
        Music row;
        if (tracks.TryGetValue(channel,out row)) { tracks.Remove(channel); row.player.Close(); }
    }
    internal static void StopAll() { foreach (var key in tracks.Keys.ToList()) Release(key); }
    internal static object Command(Row data) {
        string channel = NativeServices.Text(data,"channel"), op = NativeServices.Text(data,"op");
        Music track;
        if (op == "stop") { Release(channel); return new {}; }
        if (op == "play") {
            Release(channel);
            track = new Music { key = NativeServices.Text(data,"key"), loop = NativeServices.Flag(data,"loop") };
            tracks[channel] = track;
            track.player.Volume = Math.Min(1, Math.Max(0,NativeServices.Number(data,"volume",70) / 100));
            track.player.MediaFailed += (s,e) => {
                if (!tracks.ContainsKey(channel) || tracks[channel] != track) return;
                NativeServices.Error("Windows 无法播放这个音频，请检查文件或系统编解码器");
                if (channel=="music") NativeServices.Event("musicEnd",new { key = track.key, success = false });
                else if (channel=="game") NativeServices.Event("beatPause",new {});
                else NativeServices.Event("soundPaused",new { channel = channel });
                Release(channel);
            };
            track.player.MediaEnded += (s,e) => {
                if (!tracks.ContainsKey(channel) || tracks[channel] != track) return;
                track.player.Position = TimeSpan.Zero;
                if (track.loop) { track.player.Play(); return; }
                track.player.Pause(); track.playing = false;
                if (channel=="music") NativeServices.Event("musicEnd", new { key = track.key, success = true });
                else if (channel=="game") NativeServices.Event("beatEnd",new {});
            };
            track.player.Open(new Uri(NativeServices.Text(data,"uri"), UriKind.Absolute));
            track.player.Play(); track.playing = true;
        } else if (tracks.TryGetValue(channel, out track)) {
            switch (op) {
                case "pause": track.player.Pause(); track.playing = false; break;
                case "resume": track.player.Play(); track.playing = true; break;
                case "volume": track.player.Volume = Math.Max(0,Math.Min(1,NativeServices.Number(data,"volume") / 100)); break;
                case "loop": track.loop = NativeServices.Flag(data,"loop"); break;
                case "seek": track.player.Position = TimeSpan.FromMilliseconds(NativeServices.Number(data,"ms")); break;
            }
        } else return new { active = false };
        return new { active = track.playing, ms = (long)track.player.Position.TotalMilliseconds,
            duration = track.player.NaturalDuration.HasTimeSpan ? (long)track.player.NaturalDuration.TimeSpan.TotalMilliseconds : 0L };
    }
}
