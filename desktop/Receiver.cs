using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Threading.Tasks;
using System.Web.Script.Serialization;

namespace StreamDesktop {
    public class Status {
        public string id, name, state, title, media;
        public long positionMs, durationMs;
        public bool seekable;
        public bool? progressAccess;
        public bool ok;
        public string error, message, ticket, token;
        [ScriptIgnore] public string Peer;
        public string Caption {
            get {
                switch (state) {
                    case "locked": return "Pair this device to control playback.";
                    case "buffering": return "Buffering  ·  " + title;
                    case "playing": return "Now playing  ·  " + title;
                    case "paused": return "Paused  ·  " + title;
                    case "inactive": return "Last stream  ·  " + title;
                    default: return "Ready for a stream";
                }
            }
        }
    }

    public class Television {
        public string Id, Name, Address, Pin, Token;
        public List<string> History = new List<string>();
        [ScriptIgnore] public string Draft = "", Subtitle, Feedback = "";
        [ScriptIgnore] public Status Current;
        [ScriptIgnore] public bool Busy;
        [ScriptIgnore] public int Revision;
        public void Remember(string url) {
            History.Remove(url);
            History.Insert(0, url);
            if (History.Count > 100) History.RemoveRange(100, History.Count - 100);
        }
    }

    public static class Store {
        static readonly string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "StreamController");
        static readonly string FileName = Path.Combine(Folder, "receivers.dat");
        public static List<Television> Load() {
            if (!File.Exists(FileName)) return new List<Television>();
            byte[] bytes = ProtectedData.Unprotect(File.ReadAllBytes(FileName), null, DataProtectionScope.CurrentUser);
            return new JavaScriptSerializer().Deserialize<List<Television>>(Encoding.UTF8.GetString(bytes));
        }
        public static void Save(List<Television> items) {
            Directory.CreateDirectory(Folder);
            var data = Encoding.UTF8.GetBytes(new JavaScriptSerializer().Serialize(items));
            var temp = FileName + ".tmp";
            File.WriteAllBytes(temp, ProtectedData.Protect(data, null, DataProtectionScope.CurrentUser));
            if (File.Exists(FileName)) File.Replace(temp, FileName, null);
            else File.Move(temp, FileName);
        }
    }

    public static class Receiver {
        // Standalone .NET Framework applications can otherwise default to legacy TLS.
        static Receiver() { ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12; }

        static string Fingerprint(byte[] data) {
            using (var hash = SHA256.Create()) return BitConverter.ToString(hash.ComputeHash(data)).Replace("-","");
        }

        static async Task<Status> Request(string ip, string endpoint, HttpContent body, Television tv = null,
                                          string expected = null) {
            string pin = expected ?? (tv == null ? null : tv.Pin);
            string token = tv == null ? null : tv.Token;
            if (tv != null && (String.IsNullOrEmpty(pin) || String.IsNullOrEmpty(token))) {
                if (body != null) throw new InvalidOperationException("Pair this device first.");
                token = null;
            }
            var req = WebRequest.CreateHttp("https://" + IPAddress.Parse(ip) + ":8765/" + endpoint);
            req.Proxy = null;
            req.AllowAutoRedirect = false;
            req.KeepAlive = false;
            req.ServicePoint.Expect100Continue = false;
            string peer = null;
            req.ServerCertificateValidationCallback = (sender,cert,chain,errors) => {
                if (cert == null) return false;
                peer = Fingerprint(cert.GetRawCertData());
                return pin == null || peer == pin;
            };
            if (token != null) req.Headers[HttpRequestHeader.Authorization] = "Bearer " + token;
            using (body)
            using (var timeout = new System.Threading.CancellationTokenSource(body == null ? 5000 : 35000))
            using (timeout.Token.Register(req.Abort)) {
                if (body != null) {
                    req.Method = "POST";
                    req.ContentType = body.Headers.ContentType.ToString();
                    var bytes = await body.ReadAsByteArrayAsync();
                    req.ContentLength = bytes.Length;
                    using (var output = await req.GetRequestStreamAsync())
                        await output.WriteAsync(bytes,0,bytes.Length,timeout.Token);
                }
                using (var response = await req.GetResponseAsync())
                using (var input = response.GetResponseStream()) {
                    var buffer = new byte[65537];
                    int length = 0, count;
                    while ((count = await input.ReadAsync(buffer,length,buffer.Length-length,timeout.Token)) > 0) {
                        length += count;
                        if (length == buffer.Length) throw new InvalidDataException("Invalid TV response.");
                    }
                    var result = new JavaScriptSerializer().Deserialize<Status>(Encoding.UTF8.GetString(buffer,0,length));
                    if (body == null) {
                        if (String.IsNullOrWhiteSpace(result.id) || String.IsNullOrWhiteSpace(result.name))
                            throw new InvalidDataException("Update your TV receiver.");
                        if (token == null) result.state = "locked";
                    } else if (!result.ok) throw new InvalidDataException(result.error ?? "Command rejected.");
                    result.Peer = peer;
                    return result;
                }
            }
        }

        public static async Task<Status> BeginPair(Television tv) {
            string mouse = await Task.Run(() => {
                using (var identity = TvRemote.Identity(false)) return Fingerprint(identity.RawData);
            });
            var result = await Request(tv.Address, "pair/start", Json(new {
                id = tv.Id, name = "Windows " + Environment.MachineName, mouse
            }));
            if (String.IsNullOrEmpty(result.Peer) || String.IsNullOrEmpty(result.ticket))
                throw new InvalidDataException("Invalid pairing response.");
            return result;
        }

        public static async Task FinishPair(Television tv, Status challenge, string code) {
            var result = await Request(tv.Address, "pair/finish",
                Json(new { id = tv.Id, ticket = challenge.ticket, code }), null, challenge.Peer);
            if (String.IsNullOrEmpty(result.token)) throw new InvalidDataException("Missing pairing token.");
            tv.Pin = challenge.Peer;
            tv.Token = result.token;
        }

        public static Task<Status> Seek(Television tv, string media, long positionMs) {
            return Request(tv.Address, "seek", Json(new { id = tv.Id, media, positionMs }), tv);
        }

        public static Task<Status> Read(string ip, Television tv = null) { return Request(ip, "status", null, tv); }
        static StringContent Json(object value) {
            return new StringContent(new JavaScriptSerializer().Serialize(value), Encoding.UTF8, "application/json");
        }
        public static async Task<string> Send(Television tv, string action, string url, string srt, bool resume, string control = null) {
            Uri parsed;
            if (url != null && (!Uri.TryCreate(url, UriKind.Absolute, out parsed) ||
                (parsed.Scheme != "http" && parsed.Scheme != "https") || url.Any(Char.IsWhiteSpace)))
                throw new ArgumentException("Enter an HTTP or HTTPS video link.");
            string ip = tv.Address;
            if ((await Read(ip,tv)).id != tv.Id) throw new InvalidOperationException("TV address changed. Find TVs again.");
            if (action == "control") {
                await Request(ip, action, Json(new { action = control }),tv);
                return "Control sent.";
            }
            HttpContent payload;
            if (srt == null) payload = Json(new { url, resume });
            else {
                if (!String.Equals(Path.GetExtension(srt), ".srt", StringComparison.OrdinalIgnoreCase) ||
                    new FileInfo(srt).Length > 2097152) throw new ArgumentException("Select an SRT file up to 2 MB.");
                var data = await Task.Run(() => File.ReadAllBytes(srt));
                if (!Encoding.UTF8.GetString(data).Contains("-->")) throw new ArgumentException("The SRT needs subtitle timestamps.");
                var form = new MultipartFormDataContent();
                // NanoHTTPD expects quoted field names and treats parts with a MIME type as files.
                if (url != null) {
                    var field = new ByteArrayContent(Encoding.UTF8.GetBytes(url));
                    form.Add(field, "\"url\"");
                }
                var file = new ByteArrayContent(data);
                file.Headers.ContentType = new MediaTypeHeaderValue("application/x-subrip");
                form.Add(file, "\"subtitle\"", "\"subtitle.srt\"");
                payload = form;
            }
            var result = await Request(ip, action, payload,tv);
            if (url != null) tv.Remember(url);
            return result.message ?? "Request accepted.";
        }

        public static async Task Discover(Action<string> found) {
            var addresses = NetworkInterface.GetAllNetworkInterfaces()
                .Where(n => n.OperationalStatus == OperationalStatus.Up && n.SupportsMulticast && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
                .SelectMany(n => n.GetIPProperties().UnicastAddresses)
                .Select(a => a.Address).Where(a => a.AddressFamily == AddressFamily.InterNetwork);
            await Task.WhenAll(addresses.SelectMany(a => new[] { Browse(a, found, true), Browse(a, found, false) }));
        }

        static async Task Browse(IPAddress local, Action<string> found, bool multicast) {
            // Some receivers only answer standard multicast queries. Also try legacy unicast when port 5353 is busy.
            byte[] service = Encoding.ASCII.GetBytes("\x0a_streamctl\x04_tcp\x05local\0");
            byte[] query = new byte[] { 0x42,0x21,0,0,0,1,0,0,0,0,0,0 }.Concat(service).Concat(new byte[] {0,12,0,1}).ToArray();
            try {
                using (var udp = new UdpClient(AddressFamily.InterNetwork)) {
                    var destination = new IPEndPoint(IPAddress.Parse("224.0.0.251"), 5353);
                    if (multicast) {
                        query[0] = query[1] = 0;
                        udp.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                        udp.Client.Bind(new IPEndPoint(IPAddress.Any, 5353));
                        udp.JoinMulticastGroup(destination.Address, local);
                    } else udp.Client.Bind(new IPEndPoint(local, 0));
                    udp.Client.SetSocketOption(SocketOptionLevel.IP, SocketOptionName.MulticastInterface, local.GetAddressBytes());
                    udp.Client.SetSocketOption(SocketOptionLevel.IP, SocketOptionName.MulticastTimeToLive, 255);
                    var receive = udp.ReceiveAsync();
                    for (int pass = 0; pass < 3; pass++) {
                        await udp.SendAsync(query, query.Length, destination);
                        var timer = Task.Delay(1300);
                        while (await Task.WhenAny(receive, timer) == receive) {
                            var packet = await receive;
                            if (packet.RemoteEndPoint.Port == 5353 && packet.Buffer.Length > 12 && (packet.Buffer[2] & 128) != 0 &&
                                Encoding.ASCII.GetString(packet.Buffer).IndexOf("_streamctl", StringComparison.OrdinalIgnoreCase) >= 0)
                                found(packet.RemoteEndPoint.Address.ToString());
                            receive = udp.ReceiveAsync();
                        }
                    }
                }
            } catch (SocketException) { /* Offline or multicast-disabled interface. */ }
        }
    }
}
