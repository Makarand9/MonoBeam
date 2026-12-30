using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Windows.Devices.Bluetooth.Rfcomm;
using Windows.Devices.Enumeration;
using Windows.Networking.Sockets;
using Windows.Storage;
using Windows.Storage.Streams;

namespace MonoBeamW10M.Services
{
    public class BridgeDeviceItem
    {
        public string Id { get; set; }
        public string Name { get; set; }
        public override string ToString() { return Name ?? Id ?? "Bluetooth Device"; }
    }

    /// <summary>
    /// Universal Bluetooth Classic RFCOMM HTTP/Stream Bridge Client for Windows 10 Mobile (10.0.10586.0+).
    /// Connects to ANY paired Android phone running MonoBeam's Universal Bluetooth Bridge (no hardcoded device/MAC).
    /// Streams search, routing, traffic, live map tiles, and multi-megabyte offline map packs in 16-32 KB chunks.
    /// </summary>
    public sealed class BluetoothBridgeClient
    {
        public static readonly Guid BridgeUuid = new Guid("8f6e1c40-5b2a-4d9f-9a11-7e3b2c4d5e6f");
        public static readonly BluetoothBridgeClient Instance = new BluetoothBridgeClient();

        private static readonly byte[] MAGIC = new byte[] { (byte)'M', (byte)'B', (byte)'B', (byte)'T' };
        private const byte MSG_HTTP_GET = 1;
        private const byte MSG_HTTP_POST = 2;
        private const byte MSG_PING = 3;
        private const byte MSG_CHUNK = 10;
        private const byte MSG_END = 11;
        private const byte MSG_ERR = 12;

        private readonly SemaphoreSlim _ioLock = new SemaphoreSlim(1, 1);
        private StreamSocket _socket;
        private DataWriter _writer;
        private DataReader _reader;
        private RfcommDeviceService _service;
        private int _nextReqId = 1;

        public bool IsConnected { get { return _socket != null && _writer != null && _reader != null; } }
        public string ConnectedDeviceName { get; private set; } = "";
        public string ConnectedDeviceId { get; private set; } = "";
        public long BytesReceived { get; private set; }
        public int RequestCount { get; private set; }
        public string LastStatus { get; private set; } = "Disconnected";

        public event Action StatusChanged;

        private BluetoothBridgeClient() { }

        private void NotifyStatus(string status)
        {
            LastStatus = status ?? "";
            try { StatusChanged?.Invoke(); } catch { }
        }

        /// <summary>
        /// Discovers ALL paired Bluetooth devices advertising the MonoBeam Universal Bridge RFCOMM service.
        /// Never limited to one device.
        /// </summary>
        public async Task<List<BridgeDeviceItem>> DiscoverBridgesAsync()
        {
            var list = new List<BridgeDeviceItem>();
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

            try
            {
                string selector = RfcommDeviceService.GetDeviceSelector(RfcommServiceId.FromUuid(BridgeUuid));
                var services = await DeviceInformation.FindAllAsync(selector);
                if (services != null)
                {
                    foreach (var s in services)
                    {
                        if (s == null || string.IsNullOrEmpty(s.Id) || !seen.Add(s.Id)) continue;
                        string label = string.IsNullOrWhiteSpace(s.Name) ? "Paired Android Bridge" : s.Name;
                        list.Add(new BridgeDeviceItem { Id = s.Id, Name = label });
                    }
                }
            }
            catch { }

            return list;
        }

        /// <summary>
        /// Connects to a specific paired device ID, or auto-connects to ANY available paired MonoBeam Bridge.
        /// </summary>
        public async Task<bool> ConnectAsync(string preferredDeviceId = null)
        {
            await _ioLock.WaitAsync().ConfigureAwait(false);
            try
            {
                DisconnectInternal();
                NotifyStatus("Scanning paired Bluetooth phones...");

                var devices = await DiscoverBridgesAsync().ConfigureAwait(false);
                if (devices.Count == 0)
                {
                    NotifyStatus("No paired phone with MonoBeam Bridge found. Pair in Bluetooth Settings & turn Bridge ON on Android.");
                    return false;
                }

                // Order: preferred device first if present, then any other paired bridge device
                var ordered = new List<BridgeDeviceItem>();
                if (!string.IsNullOrEmpty(preferredDeviceId))
                {
                    foreach (var d in devices)
                        if (string.Equals(d.Id, preferredDeviceId, StringComparison.OrdinalIgnoreCase))
                            ordered.Add(d);
                }
                foreach (var d in devices)
                    if (!ordered.Contains(d))
                        ordered.Add(d);

                string lastErr = "Connection failed";
                foreach (var cand in ordered)
                {
                    try
                    {
                        NotifyStatus("Connecting to " + cand.Name + "...");
                        var svc = await RfcommDeviceService.FromIdAsync(cand.Id);
                        if (svc == null)
                        {
                            lastErr = "RFCOMM service unavailable on " + cand.Name;
                            continue;
                        }

                        var sock = new StreamSocket();
                        await sock.ConnectAsync(
                            svc.ConnectionHostName,
                            svc.ConnectionServiceName,
                            SocketProtectionLevel.BluetoothEncryptionAllowNullAuthentication);

                        _service = svc;
                        _socket = sock;
                        _writer = new DataWriter(sock.OutputStream) { ByteOrder = ByteOrder.BigEndian };
                        _reader = new DataReader(sock.InputStream) { ByteOrder = ByteOrder.BigEndian, InputStreamOptions = InputStreamOptions.None };

                        // Verify with PING handshake
                        bool pingOk = await SendPingInternalAsync().ConfigureAwait(false);
                        if (!pingOk)
                        {
                            DisconnectInternal();
                            lastErr = "Bridge handshake timed out on " + cand.Name;
                            continue;
                        }

                        ConnectedDeviceName = cand.Name;
                        ConnectedDeviceId = cand.Id;
                        try
                        {
                            ApplicationData.Current.LocalSettings.Values["BtBridgeLastDeviceId"] = cand.Id;
                            ApplicationData.Current.LocalSettings.Values["BtBridgeLastDeviceName"] = cand.Name;
                        }
                        catch { }

                        NotifyStatus("Connected: " + cand.Name);
                        return true;
                    }
                    catch (Exception ex)
                    {
                        DisconnectInternal();
                        lastErr = cand.Name + ": " + ex.Message;
                    }
                }

                NotifyStatus("Bridge failed — " + lastErr);
                return false;
            }
            finally
            {
                _ioLock.Release();
            }
        }

        public void Disconnect()
        {
            _ioLock.Wait();
            try
            {
                DisconnectInternal();
                NotifyStatus("Disconnected");
            }
            finally
            {
                _ioLock.Release();
            }
        }

        private void DisconnectInternal()
        {
            try { _writer?.DetachStream(); _writer?.Dispose(); } catch { }
            try { _reader?.DetachStream(); _reader?.Dispose(); } catch { }
            try { _socket?.Dispose(); } catch { }
            try { _service?.Dispose(); } catch { }
            _writer = null;
            _reader = null;
            _socket = null;
            _service = null;
            ConnectedDeviceName = "";
            ConnectedDeviceId = "";
        }

        private async Task<bool> SendPingInternalAsync()
        {
            try
            {
                int reqId = _nextReqId++;
                await WriteRequestInternalAsync(reqId, MSG_PING, "ping", null).ConfigureAwait(false);
                using (var ms = new MemoryStream())
                {
                    int status = await ReadResponseToStreamInternalAsync(reqId, ms, null, CancellationToken.None).ConfigureAwait(false);
                    return status == 200;
                }
            }
            catch { return false; }
        }

        public async Task<string> GetStringAsync(string url, CancellationToken ct = default(CancellationToken))
        {
            byte[] data = await GetBytesAsync(url, ct).ConfigureAwait(false);
            if (data == null) return null;
            return Encoding.UTF8.GetString(data, 0, data.Length);
        }

        public async Task<byte[]> GetBytesAsync(string url, CancellationToken ct = default(CancellationToken))
        {
            using (var ms = new MemoryStream())
            {
                bool ok = await DownloadToStreamAsync(url, ms, null, ct).ConfigureAwait(false);
                return ok ? ms.ToArray() : null;
            }
        }

        public async Task<bool> DownloadToFileAsync(string url, string destPath, Action<long, long> onProgress = null, CancellationToken ct = default(CancellationToken))
        {
            string tmpPath = destPath + ".bttmp";
            try
            {
                string dir = Path.GetDirectoryName(destPath);
                if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir)) Directory.CreateDirectory(dir);

                using (var fs = new FileStream(tmpPath, FileMode.Create, FileAccess.Write, FileShare.None, 32768))
                {
                    bool ok = await DownloadToStreamAsync(url, fs, onProgress, ct).ConfigureAwait(false);
                    if (!ok)
                    {
                        try { fs.Dispose(); } catch { }
                        try { if (File.Exists(tmpPath)) File.Delete(tmpPath); } catch { }
                        return false;
                    }
                    fs.Flush();
                }

                if (File.Exists(destPath)) File.Delete(destPath);
                File.Move(tmpPath, destPath);
                return true;
            }
            catch
            {
                try { if (File.Exists(tmpPath)) File.Delete(tmpPath); } catch { }
                return false;
            }
        }

        public async Task<bool> DownloadToStreamAsync(string url, Stream dest, Action<long, long> onProgress = null, CancellationToken ct = default(CancellationToken))
        {
            if (string.IsNullOrWhiteSpace(url) || !IsConnected) return false;

            await _ioLock.WaitAsync(ct).ConfigureAwait(false);
            try
            {
                if (!IsConnected) return false;
                int reqId = _nextReqId++;
                await WriteRequestInternalAsync(reqId, MSG_HTTP_GET, url, null).ConfigureAwait(false);
                int status = await ReadResponseToStreamInternalAsync(reqId, dest, onProgress, ct).ConfigureAwait(false);
                RequestCount++;
                NotifyStatus("Connected: " + ConnectedDeviceName + " · " + RequestCount + " req · " + FormatBytes(BytesReceived));
                return status >= 200 && status < 300;
            }
            catch (OperationCanceledException)
            {
                DisconnectInternal();
                NotifyStatus("Bridge transfer cancelled — reconnect when ready");
                return false;
            }
            catch (Exception ex)
            {
                DisconnectInternal();
                NotifyStatus("Bridge dropped: " + ex.Message);
                return false;
            }
            finally
            {
                _ioLock.Release();
            }
        }

        private async Task WriteRequestInternalAsync(int reqId, byte msgType, string url, byte[] body)
        {
            byte[] urlBytes = Encoding.UTF8.GetBytes(url ?? "");
            byte[] bodyBytes = body ?? new byte[0];

            _writer.WriteBytes(MAGIC);
            _writer.WriteInt32(reqId);
            _writer.WriteByte(msgType);
            _writer.WriteInt32(urlBytes.Length);
            if (urlBytes.Length > 0) _writer.WriteBytes(urlBytes);
            _writer.WriteInt32(bodyBytes.Length);
            if (bodyBytes.Length > 0) _writer.WriteBytes(bodyBytes);
            await _writer.StoreAsync();
        }

        private async Task<int> ReadResponseToStreamInternalAsync(int expectedReqId, Stream dest, Action<long, long> onProgress, CancellationToken ct)
        {
            long totalRead = 0;
            long expectedTotal = -1;
            int httpStatus = 200;

            while (true)
            {
                ct.ThrowIfCancellationRequested();

                // Header: 4B magic + 4B reqId + 1B msgType + 4B statusOrTotal + 4B payloadLen = 17 bytes
                uint loaded = await _reader.LoadAsync(17);
                if (loaded < 17) throw new IOException("RFCOMM stream closed");

                byte[] magic = new byte[4];
                _reader.ReadBytes(magic);
                if (magic[0] != MAGIC[0] || magic[1] != MAGIC[1] || magic[2] != MAGIC[2] || magic[3] != MAGIC[3])
                    throw new IOException("Invalid RFCOMM frame magic");

                int reqId = _reader.ReadInt32();
                byte msgType = _reader.ReadByte();
                int metaInt = _reader.ReadInt32();
                int payloadLen = _reader.ReadInt32();

                byte[] payload = null;
                if (payloadLen > 0)
                {
                    if (payloadLen > 4 * 1024 * 1024) throw new IOException("RFCOMM frame too large: " + payloadLen);
                    payload = new byte[payloadLen];
                    int offset = 0;
                    while (offset < payloadLen)
                    {
                        uint chunk = await _reader.LoadAsync((uint)(payloadLen - offset));
                        if (chunk == 0) throw new IOException("RFCOMM truncated payload");
                        byte[] part = new byte[chunk];
                        _reader.ReadBytes(part);
                        System.Buffer.BlockCopy(part, 0, payload, offset, (int)chunk);
                        offset += (int)chunk;
                    }
                }

                if (reqId != expectedReqId) continue;

                if (msgType == MSG_CHUNK)
                {
                    if (metaInt > 0 && expectedTotal < 0) expectedTotal = metaInt;
                    if (payload != null && payload.Length > 0)
                    {
                        dest.Write(payload, 0, payload.Length);
                        totalRead += payload.Length;
                        BytesReceived += payload.Length;
                        try { onProgress?.Invoke(totalRead, expectedTotal); } catch { }
                    }
                }
                else if (msgType == MSG_END)
                {
                    httpStatus = metaInt > 0 ? metaInt : 200;
                    return httpStatus;
                }
                else if (msgType == MSG_ERR)
                {
                    httpStatus = metaInt > 0 ? metaInt : 500;
                    return httpStatus;
                }
            }
        }

        private static string FormatBytes(long b)
        {
            if (b >= 1024L * 1024L) return (b / (1024.0 * 1024.0)).ToString("0.0") + " MB";
            if (b >= 1024L) return (b / 1024.0).ToString("0") + " KB";
            return b + " B";
        }
    }
}
