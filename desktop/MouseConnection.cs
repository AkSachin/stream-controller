using System;
using System.Collections.Concurrent;
using System.IO;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Threading;
using System.Threading.Tasks;

namespace StreamDesktop {
    // The streaming API is never used to authorize or send pointer input.
    internal sealed class MouseConnection : IDisposable {
        readonly TcpClient client = new TcpClient();
        readonly BlockingCollection<byte[]> outgoing = new BlockingCollection<byte[]>(48);
        readonly CancellationTokenSource stop = new CancellationTokenSource();
        readonly string host, pin;
        public MouseConnection(TvRemote remote, string address) {
            host = address;
            pin = remote.MousePin;
        }

        public void Queue(int action, int x, int y) {
            if (stop.IsCancellationRequested) return;
            if (!outgoing.TryAdd(new byte[] { (byte)action, (byte)(x>>8), (byte)x, (byte)(y>>8), (byte)y }))
                Dispose();
        }

        public void Run(Action<string> compare, Action connected) {
            var token = stop.Token;
            token.ThrowIfCancellationRequested();
            if (!client.ConnectAsync(host,8766).Wait(5000)) throw new TimeoutException();
            client.NoDelay = true;
            byte[] peer = null;
            byte[] trusted = File.Exists(pin) ? File.ReadAllBytes(pin) : null;
            using (var local = TvRemote.Identity(false))
            using (var tls = new SslStream(client.GetStream(), false, (s,cert,chain,errors) => {
                if (cert == null) return false;
                peer = cert.GetRawCertData();
                return trusted == null || Convert.ToBase64String(peer) == Convert.ToBase64String(trusted);
            }, (s,target,certs,remote,issuers) => local)) {
                tls.ReadTimeout = 7000;
                tls.WriteTimeout = 4000;
                tls.AuthenticateAsClient(host,new X509CertificateCollection {local},SslProtocols.Tls12,false);
                if (!tls.IsMutuallyAuthenticated || peer == null) throw new AuthenticationException();
                int status = tls.ReadByte();
                if (status == 1) {
                    byte[] pair = new byte[peer.Length + local.RawData.Length];
                    peer.CopyTo(pair,0);
                    local.RawData.CopyTo(pair,peer.Length);
                    using (var sha = SHA256.Create()) {
                        var code = BitConverter.ToString(sha.ComputeHash(pair)).Replace("-","").Substring(0,10);
                        compare(code.Insert(5," "));
                    }
                    tls.ReadTimeout = 65000;
                    status = tls.ReadByte();
                } else if (trusted == null && status == 0) {
                    throw new AuthenticationException("Forget approved mouse PCs on the TV and pair again.");
                }
                if (status != 0) throw new AuthenticationException();
                token.ThrowIfCancellationRequested();
                if (trusted == null) File.WriteAllBytes(pin,peer);
                tls.ReadTimeout = 3500;
                connected();
                var clock = System.Diagnostics.Stopwatch.StartNew();
                while (!token.IsCancellationRequested) {
                    byte[] frame;
                    if (outgoing.TryTake(out frame,900,token)) {
                        // Discard outdated positions after a network stall. Preserve every
                        // button transition and its exact coordinates.
                        byte[] nextFrame;
                        while (frame[0] == 1 && outgoing.TryTake(out nextFrame)) frame = nextFrame;
                        tls.Write(frame,0,frame.Length);
                    }
                    if (clock.ElapsedMilliseconds >= 850) {
                        tls.Write(new byte[5],0,5);
                        if (tls.ReadByte()!=0) throw new EndOfStreamException();
                        clock.Restart();
                    }
                }
            }
        }

        public void Dispose() {
            if (stop.IsCancellationRequested) return;
            stop.Cancel();
            client.Close();
        }
    }
}
