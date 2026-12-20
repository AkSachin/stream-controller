using System.Collections.Concurrent;
using System;
using System.Collections.Generic;
using System.IO;
using System.Net.Sockets;
using System.Net.Security;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace StreamDesktop {
    // Android TV Remote Service v2: length-prefixed protobuf messages over mutual TLS.
    internal sealed class TvRemote : IDisposable {
        readonly string host, pinFile;
        string UniquePin { get { return pinFile + ".v2"; } }
        public bool LegacyPairing { get { return !File.Exists(UniquePin) && File.Exists(pinFile); } }
        readonly object writes = new object();
        readonly CancellationTokenSource stop = new CancellationTokenSource();
        readonly BlockingCollection<byte[]> keys = new BlockingCollection<byte[]>(20);
        TcpClient client;
        SslStream stream;
        X509Certificate2 local, peer;
        volatile bool ready;
        static readonly string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "StreamController","Remote");
        public bool Paired { get { return File.Exists(UniquePin) || File.Exists(pinFile); } }
        public TvRemote(Television tv) {
            host = tv.Address;
            using (var sha = SHA256.Create())
                pinFile = Path.Combine(Folder, BitConverter.ToString(sha.ComputeHash(Encoding.UTF8.GetBytes(tv.Id))) + ".pin");
        }

        internal string MousePin { get { return pinFile + ".mouse"; } }
        internal static X509Certificate2 Identity(bool legacy) {
            Directory.CreateDirectory(Folder);
            string file = Path.Combine(Folder,legacy ? "identity.dat" : "identity-v2.dat");
            if (legacy && !File.Exists(file)) throw new AuthenticationException("Pair again.");
            if (!File.Exists(file)) {
                using (var rsa = RSA.Create()) {
                    rsa.KeySize = 2048;
                    var name = "Stream Controller Windows-" + Guid.NewGuid().ToString("N").Substring(0,12);
                    var request = new CertificateRequest("CN=" + name, rsa, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
                    using (var cert = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(10))) {
                        var encrypted = ProtectedData.Protect(cert.Export(X509ContentType.Pfx), null, DataProtectionScope.CurrentUser);
                        // Only publish a complete identity, even if two instances pair at once.
                        string pending = file + "." + Guid.NewGuid().ToString("N");
                        try {
                            File.WriteAllBytes(pending, encrypted);
                            try { File.Move(pending, file); }
                            catch (IOException) { if (!File.Exists(file)) throw; }
                        } finally { File.Delete(pending); }
                    }
                }
            }
            var bytes = ProtectedData.Unprotect(File.ReadAllBytes(file), null, DataProtectionScope.CurrentUser);
            return new X509Certificate2(bytes, "", X509KeyStorageFlags.UserKeySet);
        }

        void Connect(bool pair) {
            bool legacy = !pair && LegacyPairing;
            if (local == null) local = Identity(legacy);
            var pin = pair ? null : File.ReadAllBytes(legacy ? pinFile : UniquePin);
            client = new TcpClient();
            stop.Token.ThrowIfCancellationRequested();
            var connecting = client.ConnectAsync(host, pair ? 6467 : 6466);
            if (!connecting.Wait(6000)) throw new TimeoutException("TV is unreachable.");
            client.NoDelay = true;
            stream = new SslStream(client.GetStream(), false, (sender,cert,chain,errors) => {
                if (cert == null) return false;
                peer = new X509Certificate2(cert);
                // Only the explicit, code-confirmed pairing session may learn a new certificate.
                return pair || Convert.ToBase64String(pin) == Convert.ToBase64String(peer.RawData);
            }, (sender,target,certs,remote,issuers) => local);
            stream.ReadTimeout = 15000;
            stream.WriteTimeout = 6000;
            stream.AuthenticateAsClient(host, new X509CertificateCollection {local}, SslProtocols.Tls12, false);
            if (!stream.IsMutuallyAuthenticated) throw new AuthenticationException("Pairing required.");
        }

        static byte[] Join(params byte[][] fields) {
            using (var result = new MemoryStream()) {
                foreach (var field in fields) result.Write(field,0,field.Length);
                return result.ToArray();
            }
        }
        static byte[] Number(int n) {
            var value = new List<byte>();
            while (n < 0 || n >= 128) { value.Add((byte)(n | 128)); n = (int)((uint)n >> 7); }
            value.Add((byte)n);
            return value.ToArray();
        }
        static byte[] Int(int tag, int n) { return Join(Number(tag*8), Number(n)); }
        static byte[] Field(int tag, params byte[][] fields) {
            var data = Join(fields);
            return Join(Number(tag*8+2),Number(data.Length),data);
        }
        static byte[] Text(int tag,string s) { return Field(tag,Encoding.UTF8.GetBytes(s)); }
        static int ReadInt(Stream source) {
            int n=0;
            for (int shift=0; shift<35; shift+=7) {
                int b=source.ReadByte();
                if (b<0) throw new EndOfStreamException();
                n |= (b & 127) << shift;
                if (b<128) return n;
            }
            throw new InvalidDataException();
        }
        static byte[] ReadBytes(Stream source) {
            int length=ReadInt(source);
            if (length<0 || length>1048576) throw new InvalidDataException();
            var bytes = new byte[length];
            for (int offset=0; offset<length;) {
                int count=source.Read(bytes,offset,length-offset);
                if (count==0) throw new EndOfStreamException();
                offset+=count;
            }
            return bytes;
        }
        static Dictionary<int,object> Parse(byte[] bytes) {
            var fields=new Dictionary<int,object>();
            using (var s=new MemoryStream(bytes)) {
                while (s.Position<s.Length) {
                    int key=ReadInt(s);
                    switch (key & 7) {
                        case 0: fields[key>>3]=ReadInt(s); break;
                        case 2: fields[key>>3]=ReadBytes(s); break;
                        case 1: s.Position+=8; break;
                        case 5: s.Position+=4; break;
                        default: throw new InvalidDataException();
                    }
                }
            }
            return fields;
        }
        void Send(byte[] message) {
            var packet=Join(Number(message.Length),message);
            lock(writes) stream.Write(packet,0,packet.Length);
        }
        void Exchange(int tag,int expected,params byte[][] fields) {
            Send(Join(Int(1,2),Int(2,200),Field(tag,fields)));
            var result=Parse(ReadBytes(stream));
            if (!result.ContainsKey(expected) || (int)result[2]!=200) throw new InvalidDataException("TV declined pairing.");
        }
        public void BeginPair() {
            Connect(true);
            Exchange(10,11,Text(1,"atvremote"),Text(2,local.GetNameInfo(X509NameType.SimpleName,false)));
            var format=Field(1,Int(1,3),Int(2,6));
            Exchange(20,20,format,Int(3,1));
            Exchange(30,31,format,Int(2,1));
        }
        public void Confirm(string code) {
            if (code.Length!=6) throw new ArgumentException("Enter six characters.");
            using (var first=local.GetRSAPublicKey())
            using (var second=peer.GetRSAPublicKey())
            using (var sha=SHA256.Create()) {
                var a=first.ExportParameters(false);
                var b=second.ExportParameters(false);
                var suffix=new byte[] { Convert.ToByte(code.Substring(2,2),16),Convert.ToByte(code.Substring(4,2),16) };
                var proof=sha.ComputeHash(Join(a.Modulus,a.Exponent,b.Modulus,b.Exponent,suffix));
                if (proof[0]!=Convert.ToByte(code.Substring(0,2),16)) throw new ArgumentException("Incorrect TV code.");
                Exchange(40,41,Field(1,proof));
            }
            stop.Token.ThrowIfCancellationRequested();
            File.WriteAllBytes(UniquePin,peer.RawData);
            stream.Dispose(); client.Close(); peer.Dispose();
        }

        public void Listen(Action connected) {
            Connect(false);
            int features=103; // ping, keys, power, volume
            while (!stop.IsCancellationRequested) {
                var msg=Parse(ReadBytes(stream));
                if (msg.ContainsKey(1)) {
                    features &= (int)Parse((byte[])msg[1])[1];
                    keyboardAvailable=(features & 4)!=0;
                    Send(Field(1,Int(1,features),Field(2,Int(3,1),Text(4,"1"),Text(5,"atvremote"),Text(6,"1.0.0"))));
                } else if (msg.ContainsKey(2)) {
                    Send(Field(2,Int(1,features)));
                } else if (msg.ContainsKey(8)) {
                    var ping=Parse((byte[])msg[8]);
                    Send(Field(9,Int(1,ping.ContainsKey(1)?(int)ping[1]:0)));
                } else if (msg.ContainsKey(20)) UpdateEditor(20,(byte[])msg[20]);
                else if (msg.ContainsKey(21)) UpdateEditor(21,(byte[])msg[21]);
                else if (msg.ContainsKey(22)) UpdateEditor(22,(byte[])msg[22]);
                else if (msg.ContainsKey(40) && !ready) {
                    stream.ReadTimeout=60000;
                    ready=true;
                    Task.Run((Action)WriteKeys);
                    connected();
                } else if (msg.ContainsKey(3)) throw new IOException("Remote command rejected.");
            }
        }
        volatile bool keyboardAvailable;
        int? editorId, fieldId;
        int batchEditor, batchField;
        readonly object editorLock = new object();

        static int Counter(Dictionary<int,object> data,int key) {
            object value;
            return data.TryGetValue(key,out value) && value is int ? (int)value : 0;
        }
        static int NestedCounter(Dictionary<int,object> data,int key) {
            object value;
            return data.TryGetValue(key,out value) && value is byte[] ? Counter(Parse((byte[])value),1) : 0;
        }
        void UpdateEditor(int tag,byte[] bytes) {
            var data=Parse(bytes);
            lock(editorLock) {
                if(tag==20) {
                    batchEditor=batchField=0;
                    editorId=NestedCounter(data,1);
                    fieldId=NestedCounter(data,2);
                    if(editorId==0) editorId=null;
                    if(fieldId==0) fieldId=null;
                } else if(tag==21) {
                    batchEditor=Counter(data,1);
                    batchField=Counter(data,2);
                } else if(data.ContainsKey(2)) fieldId=NestedCounter(data,2);
            }
        }
        public bool TypeText(string value) {
            if(!ready || !keyboardAvailable || stop.IsCancellationRequested || String.IsNullOrEmpty(value)) return false;
            var selection=Field(2,Int(1,value.Length),Int(2,value.Length),Text(3,value));
            lock(editorLock) {
                return keys.TryAdd(Field(21,Int(1,editorId ?? batchEditor),Int(2,fieldId ?? batchField),
                    Field(3,Int(1,1),selection)));
            }
        }
        void WriteKeys() {
            try { foreach (var command in keys.GetConsumingEnumerable(stop.Token)) Send(command); }
            catch (OperationCanceledException) { }
            catch (Exception) { client.Close(); }
        }
        public void Key(int code) {
            if (ready && !stop.IsCancellationRequested) keys.TryAdd(Field(10,Int(1,code),Int(2,3)));
        }
        public void Dispose() {
            ready=false;
            stop.Cancel();
            if (client!=null) client.Close();
            if (local!=null) local.Dispose();
            if (peer!=null) peer.Dispose();
        }
    }
}
