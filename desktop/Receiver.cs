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
        public string error, message;
        public string Caption {
            get {
                switch (state) {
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
        public string Id, Name, Address;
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
        static readonly HttpClient Client = new HttpClient(new HttpClientHandler {
            UseProxy = false, AllowAutoRedirect = false
        }) { Timeout = TimeSpan.FromSeconds(35), MaxResponseContentBufferSize = 65536 };

        static async Task<Status> Request(string ip, string endpoint, HttpContent body) {
            var url = "http://" + IPAddress.Parse(ip) + ":8765/" + endpoint;
            using (var request = new HttpRequestMessage(body == null ? HttpMethod.Get : HttpMethod.Post, url))
            using (var timeout = new System.Threading.CancellationTokenSource(body == null ? 3500 : 35000)) {
                request.Content = body;
                using (var response = await Client.SendAsync(request, timeout.Token)) {
                    response.EnsureSuccessStatusCode();
                    var result = new JavaScriptSerializer().Deserialize<Status>(await response.Content.ReadAsStringAsync());
                    if (body == null) {
                        if (String.IsNullOrWhiteSpace(result.id) || String.IsNullOrWhiteSpace(result.name))
                            throw new InvalidDataException("Update the TV receiver to use desktop control.");
                    } else if (!result.ok) throw new InvalidDataException(result.error ?? "Command rejected.");
                    return result;
                }
            }
        }

        public static Task<Status> Seek(Television tv, string media, long positionMs) {
            return Request(tv.Address, "seek", Json(new { id = tv.Id, media, positionMs }));
        }

        public static Task<Status> Read(string ip) { return Request(ip, "status", null); }
        static StringContent Json(object value) {
            return new StringContent(new JavaScriptSerializer().Serialize(value), Encoding.UTF8, "application/json");
        }
        public static async Task<string> Send(Television tv, string action, string url, string srt, bool resume, string control = null) {
            Uri parsed;
            if (url != null && (!Uri.TryCreate(url, UriKind.Absolute, out parsed) ||
                (parsed.Scheme != "http" && parsed.Scheme != "https") || url.Any(Char.IsWhiteSpace)))
                throw new ArgumentException("Enter an HTTP or HTTPS video link.");
            string ip = tv.Address;
            if ((await Read(ip)).id != tv.Id) throw new InvalidOperationException("TV address changed. Find TVs again.");
            if (action == "control") {
                await Request(ip, action, Json(new { action = control }));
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
            var result = await Request(ip, action, payload);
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
