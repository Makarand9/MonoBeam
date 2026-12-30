using Windows.Devices.Enumeration;
using Windows.Devices.Bluetooth.Rfcomm;
using Windows.Storage.Streams;
using Windows.Networking.Sockets;
using Windows.Networking;
using Windows.Data.Json;
using System.Net.Http;
using System;
using Windows.UI.Xaml.Shapes;
using Windows.UI.Xaml.Media.Imaging;
using Windows.Foundation;
using System.Threading;
using System.Threading.Tasks;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Text;
using Windows.Devices.Geolocation;
using Windows.Devices.Sensors;
using Windows.Media.SpeechRecognition;
using Windows.Storage;
using Windows.System.Display;
using Windows.UI;
using Windows.UI.Core;
using Windows.UI.Xaml;
using Windows.UI.Xaml.Controls;
using Windows.UI.Xaml.Input;
using Windows.UI.Xaml.Media;
using MonoBeamW10M.Services;

namespace MonoBeamW10M
{
    public sealed partial class MainPage : Page
    {
        private readonly MonoBeamNetworkService _net = new MonoBeamNetworkService();
        private readonly CompositionGpuEnhancer _gpu = new CompositionGpuEnhancer();
        private int _lastAnimatedRouteCount = -1;
        private double _lastAnimatedRouteLat = 0.0;
        private MonoBeamAudioService _audio;
        private Geolocator _geolocator;
        private DisplayRequest _displayRequest;

        private bool _isDark = true;
        private bool _navigating = false;
        private bool _oledActive;
        private bool _hudActive;
        private bool _hudMirrored = true;
        private int _hudDimLevel = 0;
        private bool _topoEnabled = false;
        private int? _altitudeMeters = null;
        private int _stepIndex;
        private double _lastHeadingDeg = 0.0;
        private double _prevFixLat = 0.0;
        private double _prevFixLon = 0.0;
        private double _currentStepInitialDistM = 1.0;
        private int _offRouteHits = 0;
        private long _lastRerouteMs = 0;
        private long _lastHudMapDrawMs = 0;
        private bool _ecoModeEnabled = false;
        private bool _ecoModeLoaded = false;
        private bool _btBridgeAutoLoaded = false;
        private List<BridgeDeviceItem> _discoveredBtBridges = new List<BridgeDeviceItem>();
        private DispatcherTimer _searchDebounceTimer;
        private int _searchSeq = 0;
        private List<WorldLanguageItem> _filteredLanguages = new List<WorldLanguageItem>();
        private bool _timelineTabPlacesTappable = true;
        private double _lastSpeedMps = 0.0;
        private bool _initializingLanguage = true;
        private int _keepScreenOnMode = 0;
        private DispatcherTimer _oledBurnInTimer;
        private int _oledBurnInStep = 0;
        private bool _announced500;
        private bool _announced100;
        private string _travelMode = "Drive";
        private bool _useMiles = false;
        private bool _speedAlertEnabled = true;
        private int _speedLimitKmh = 80;
        private int _voiceModeIdx = 0;

        private double _curLat = 19.8762;
        private bool _hasFirstLiveFix = false;
        private double _curLon = 75.3433;
        private int _zoom = 13;

        private PlaceItem _selectedPlace;
        private readonly TimelineService _timeline = new TimelineService();
        private long _navStartedAtMs = 0;
        private double _navStartDistKm = 0.0;
        private long _lastSnapToRoadMs = 0;
        private double _lastSnapLat = 0.0;
        private double _lastSnapLon = 0.0;
        private Compass _compass;
        private bool _compassHeadingMode = false;
        private long _lastLocateTapMs = 0;
        private int _timelineSubTab = 0;
        private int _timelineDayOffset = 0;
        private PlaceItem _plannerOrigin = null;
        private PlaceItem _plannerDest = null;
        private bool _plannerEditingOrigin = false;
        private List<PlaceItem> _plannerResults = new List<PlaceItem>();
        private DispatcherTimer _syncRoomTimer;
        private static readonly HttpClient _syncHttp = new HttpClient();
        private long _syncLastSec = 0;
        private readonly HashSet<string> _syncSeenIds = new HashSet<string>();
        private readonly HashSet<string> _syncSeenSessionActions = new HashSet<string>();
        private DatagramSocket _lanSyncSocket;
        private RfcommServiceProvider _btSyncProvider;
        private StreamSocketListener _btSyncListener;
        private string _activeSyncSessionId = "";
        private string _pendingHandoffSessionId = "";
        private string _pendingHandoffDestName = "";
        private double _pendingHandoffLat = 0;
        private double _pendingHandoffLon = 0;
        private PlaceItem _customStartPlace;
        private bool _hasValidFix = false;
        private NavRouteResult _currentRoute;
        private List<NavRouteResult> _routeOptions = new List<NavRouteResult>();
        private int _selectedRouteOptionIndex = 0;
        private List<PlaceItem> _waypoints = new List<PlaceItem>();
        private long _lastZoomAdaptMs = 0;
        private double _lastZoomAdaptKmh = -1.0;
        private long _lastGpsFixUnixMs = 0;
        private DispatcherTimer _tunnelCoastTimer;
        private List<PlaceItem> _savedPlaces = new List<PlaceItem>();
        private readonly OfflineTileEngine _tiles = new OfflineTileEngine();
        private readonly List<DistrictRegion> _districtCatalog = OfflineTileEngine.GetWorldCatalog();
        private readonly HashSet<string> _inFlightTiles = new HashSet<string>();
        private readonly Dictionary<string, Image> _activeTileImages = new Dictionary<string, Image>();
        private string _lastTileKeyPrefix = "";
        private readonly Dictionary<string, Image> _activeTrafficImages = new Dictionary<string, Image>();
        private readonly Dictionary<string, Image> _activeTopoImages = new Dictionary<string, Image>();
        private readonly HashSet<string> _inFlightTopo = new HashSet<string>();
        private int _lastTopoZoom = -1;
        private readonly HashSet<string> _inFlightTraffic = new HashSet<string>();
        private int _lastTrafficZoom = -1;
        private CancellationTokenSource _downloadCts;
        private double _viewLat = 19.8762;
        private double _viewLon = 75.3433;
        private string _selectedState = "";
        private int _offlineLevel = 0;
        private string _selectedContinent = "";
        private string _selectedCountry = "";
        private bool _isDownloading = false;

        private readonly Dictionary<string, List<string>> _worldCatalog = new Dictionary<string, List<string>>
        {
            { "Asia", new List<string> { "India", "Japan", "Singapore", "Thailand", "United Arab Emirates" } },
            { "Europe", new List<string> { "Germany", "France", "United Kingdom", "Italy", "Spain" } },
            { "North America", new List<string> { "United States", "Canada", "Mexico" } },
            { "South America", new List<string> { "Brazil", "Argentina", "Colombia" } },
            { "Africa", new List<string> { "South Africa", "Kenya", "Egypt" } },
            { "Australia & Oceania", new List<string> { "Australia", "New Zealand" } }
        };

        public static MainPage Current { get; private set; }

        public MainPage()
        {
            Current = this;
            this.InitializeComponent();
            this.SizeChanged += MainPage_SizeChanged;
            Windows.UI.Core.SystemNavigationManager.GetForCurrentView().BackRequested += MainPage_BackRequested;
            try { Windows.System.MemoryManager.AppMemoryUsageIncreased += MemoryManager_AppMemoryUsageIncreased; } catch { }
            _audio = new MonoBeamAudioService(VoicePlayer, ChimePlayer);
            LoadSettings();
            ApplyThemeAndLoadMap();
            InitLocation();
            PushLiveTileUpdate();
        }

        private async void MemoryManager_AppMemoryUsageIncreased(object sender, object e)
        {
            try
            {
                var lvl = Windows.System.MemoryManager.AppMemoryUsageLevel;
                if (lvl == Windows.System.AppMemoryUsageLevel.High || lvl == Windows.System.AppMemoryUsageLevel.OverLimit)
                {
                    await Dispatcher.RunAsync(Windows.UI.Core.CoreDispatcherPriority.High, () =>
                    {
                        try
                        {
                            foreach (var img in _activeTopoImages.Values) img.Source = null;
                            TopoLayerCanvas.Children.Clear();
                            _activeTopoImages.Clear();
                            foreach (var child in TrafficLayerCanvas.Children)
                            {
                                var im = child as Image;
                                if (im != null) im.Source = null;
                            }
                            TrafficLayerCanvas.Children.Clear();
                            GC.Collect(GC.MaxGeneration, GCCollectionMode.Forced, false);
                        }
                        catch { }
                    });
                }
            }
            catch { }
        }

        private void LoadSettings()
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            if (local.ContainsKey("last_gps_lat") && local.ContainsKey("last_gps_lon"))
            {
                try
                {
                    double savedLat = Convert.ToDouble(local["last_gps_lat"]);
                    double savedLon = Convert.ToDouble(local["last_gps_lon"]);
                    if (!double.IsNaN(savedLat) && !double.IsInfinity(savedLat) && Math.Abs(savedLat) <= 90.0 &&
                        !double.IsNaN(savedLon) && !double.IsInfinity(savedLon) && Math.Abs(savedLon) <= 180.0)
                    {
                        _curLat = savedLat;
                        _curLon = savedLon;
                        _viewLat = _curLat;
                        _viewLon = _curLon;
                    }
                }
                catch { }
            }
            if (local.ContainsKey("TomTomKey")) TomTomKeyBox.Text = local["TomTomKey"] as string ?? "";
            if (local.ContainsKey("SyncRoomCode") && SyncRoomBox != null)
            {
                string savedRoom = local["SyncRoomCode"] as string ?? "";
                SyncRoomBox.Text = savedRoom;
                if (SyncRoomActiveText != null) SyncRoomActiveText.Text = string.IsNullOrWhiteSpace(savedRoom) ? "" : ("active: " + savedRoom);
            }
            if (local.ContainsKey("KeepScreenOnMode")) _keepScreenOnMode = Convert.ToInt32(local["KeepScreenOnMode"]);
            if (KeepScreenComboBox != null) KeepScreenComboBox.SelectedIndex = Math.Max(0, Math.Min(2, _keepScreenOnMode));
            InitLanguageAndDynamicsUi();
            StartSyncRoomPolling();
            var _offTask = StartOfflineSyncTransportsAsync();
            if (local.ContainsKey("LiveTraffic")) TrafficToggle.IsOn = (bool)local["LiveTraffic"];
            if (local.ContainsKey("DarkTheme")) _isDark = (bool)local["DarkTheme"];
            if (local.ContainsKey("WifiAutoUpdate")) WifiAutoUpdateToggle.IsOn = (bool)local["WifiAutoUpdate"];
            if (local.ContainsKey("EcoRenderMode"))
            {
                _ecoModeEnabled = (bool)local["EcoRenderMode"];
            }
            else
            {
                try
                {
                    var eas = new Windows.Security.ExchangeActiveSyncProvisioning.EasClientDeviceInformation();
                    string prod = ((eas.SystemProductName ?? "") + " " + (eas.FriendlyName ?? "")).ToUpperInvariant();
                    _ecoModeEnabled = prod.Contains("1020") || prod.Contains("RM-875") || prod.Contains("RM-876") || prod.Contains("RM-877") || prod.Contains("909");
                }
                catch { _ecoModeEnabled = false; }
            }
            _ecoModeLoaded = true;
            InitUniversalBluetoothBridge();
            if (EcoModeToggle != null) EcoModeToggle.IsOn = _ecoModeEnabled;
            DarkThemeToggle.IsOn = _isDark;
            if (ThemeToggleIcon != null) ThemeToggleIcon.Text = _isDark ? "\uE706" : "\uE708";
        }

        private string GetTomTomKey()
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            return local.ContainsKey("TomTomKey") ? (local["TomTomKey"] as string ?? "") : "";
        }

        private void ApplyThemeAndLoadMap()
        {
            try
            {
                if (Windows.Foundation.Metadata.ApiInformation.IsTypePresent("Windows.UI.ViewManagement.StatusBar"))
                {
                    var sbType = Type.GetType("Windows.UI.ViewManagement.StatusBar, Windows, ContentType=WindowsRuntime");
                    if (sbType != null)
                    {
                        var getMethod = System.Reflection.RuntimeReflectionExtensions.GetRuntimeMethod(sbType, "GetForCurrentView", new Type[0]);
                        var sb = getMethod != null ? getMethod.Invoke(null, null) : null;
                        if (sb != null)
                        {
                            var bgOp = System.Reflection.RuntimeReflectionExtensions.GetRuntimeProperty(sbType, "BackgroundOpacity");
                            if (bgOp != null) bgOp.SetValue(sb, 0.0);
                            var fgProp = System.Reflection.RuntimeReflectionExtensions.GetRuntimeProperty(sbType, "ForegroundColor");
                            if (fgProp != null) fgProp.SetValue(sb, (_oledActive || _isDark) ? Colors.White : Color.FromArgb(255, 20, 22, 25));
                        }
                    }
                }
            }
            catch { }
            Color bg = _oledActive ? Colors.Black : (_isDark ? Color.FromArgb(255, 17, 19, 22) : Color.FromArgb(255, 244, 244, 242));
            Color barBg = _isDark ? Color.FromArgb(238, 20, 22, 25) : Color.FromArgb(245, 255, 255, 255);
            Color barFg = _isDark ? Colors.White : Color.FromArgb(255, 20, 22, 25);

            RootGrid.Background = new SolidColorBrush(bg);
            NativeMapHost.Background = new SolidColorBrush(bg);
            SearchBarPanel.Background = new SolidColorBrush(barBg);
            if (DirectionsFabBorder != null)
            {
                DirectionsFabBorder.Background = new SolidColorBrush(_isDark ? Color.FromArgb(230, 10, 12, 15) : Color.FromArgb(240, 245, 246, 248));
            }
            SearchBox.Foreground = new SolidColorBrush(barFg);
            BottomNavBar.Background = new SolidColorBrush(barBg);
            var tabFg = new SolidColorBrush(barFg);
            var tabMuted = new SolidColorBrush(_isDark ? Color.FromArgb(255, 165, 172, 180) : Color.FromArgb(255, 70, 74, 80));
            var pillOn = new SolidColorBrush(Color.FromArgb(255, 24, 29, 36));
            var pillOff = new SolidColorBrush(Colors.Transparent);
            bool mOn = MapTab.Visibility == Visibility.Visible;
            bool oOn = OfflineTab.Visibility == Visibility.Visible;
            bool sOn = SavedTab.Visibility == Visibility.Visible;
            bool gOn = SettingsTab.Visibility == Visibility.Visible;
            if (TabMapPill != null) TabMapPill.Background = mOn ? pillOn : pillOff;
            if (TabOfflinePill != null) TabOfflinePill.Background = oOn ? pillOn : pillOff;
            if (TabSavedPill != null) TabSavedPill.Background = sOn ? pillOn : pillOff;
            if (TabSettingsPill != null) TabSettingsPill.Background = gOn ? pillOn : pillOff;
            if (TabMapIcon != null) TabMapIcon.Foreground = mOn ? tabFg : tabMuted;
            if (TabMapLabel != null) TabMapLabel.Foreground = mOn ? tabFg : tabMuted;
            if (TabOfflineIcon != null) TabOfflineIcon.Foreground = oOn ? tabFg : tabMuted;
            if (TabOfflineLabel != null) TabOfflineLabel.Foreground = oOn ? tabFg : tabMuted;
            if (TabSavedIcon != null) TabSavedIcon.Foreground = sOn ? tabFg : tabMuted;
            if (TabSavedLabel != null) TabSavedLabel.Foreground = sOn ? tabFg : tabMuted;
            if (TabSettingsIcon != null) TabSettingsIcon.Foreground = gOn ? tabFg : tabMuted;
            if (TabSettingsLabel != null) TabSettingsLabel.Foreground = gOn ? tabFg : tabMuted;
            if (ThemeToggleIcon != null) ThemeToggleIcon.Text = _isDark ? "\uE706" : "\uE708";

            if (_oledActive)
            {
                NativeRouteLine.Stroke = new SolidColorBrush(Colors.White);
                NativeRouteLine.StrokeThickness = 7;
                NativeGpsDot.Fill = new SolidColorBrush(Colors.White);
                NativeGpsDot.Stroke = new SolidColorBrush(Colors.Black);
            }
            else if (_isDark)
            {
                NativeRouteLine.Stroke = new SolidColorBrush(Colors.White);
                NativeRouteLine.StrokeThickness = 6;
                NativeGpsDot.Fill = new SolidColorBrush(Colors.White);
                NativeGpsDot.Stroke = new SolidColorBrush(Color.FromArgb(255, 17, 19, 22));
            }
            else
            {
                NativeRouteLine.Stroke = new SolidColorBrush(Color.FromArgb(255, 17, 19, 22));
                NativeRouteLine.StrokeThickness = 6;
                NativeGpsDot.Fill = new SolidColorBrush(Color.FromArgb(255, 17, 19, 22));
                NativeGpsDot.Stroke = new SolidColorBrush(Colors.White);
            }
            if (_tiles != null) _tiles.TomTomApiKey = GetTomTomKey();
            SyncMapStateToJs();
        }

        // Pure Native UWP XAML Offline Tile Renderer (ZERO WebView, ZERO [X] icons!)
        private void SyncMapStateToJs()
        {
            double w = NativeMapHost.ActualWidth;
            double h = NativeMapHost.ActualHeight;
            if (w < 10 || h < 10) return;

            if (_navigating || _oledActive)
            {
                _viewLat = _curLat;
                _viewLon = _curLon;
            }

            double cx = OfflineTileEngine.LonToTileXDouble(_viewLon, _zoom) * 256.0;
            double cy = OfflineTileEngine.LatToTileYDouble(_viewLat, _zoom) * 256.0;
            double ox = cx - w / 2.0;
            double oy = cy - h / 2.0;

            {
                TileLayerCanvas.Visibility = Visibility.Visible;
                TileLayerCanvas.Opacity = _oledActive ? 0.42 : 1.0;
                bool useDarkTiles = _oledActive ? true : _isDark;
                string prefix = (useDarkTiles ? "d_" : "l_") + _zoom + "_";
                if (_lastTileKeyPrefix != prefix)
                {
                    TileLayerCanvas.Children.Clear();
                    _activeTileImages.Clear();
                    _lastTileKeyPrefix = prefix;
                }

                int x0 = (int)Math.Floor(ox / 256.0);
                int y0 = (int)Math.Floor(oy / 256.0);
                int x1 = (int)Math.Floor((ox + w) / 256.0);
                int y1 = (int)Math.Floor((oy + h) / 256.0);
                int maxT = (int)Math.Pow(2, _zoom);
                var neededKeys = new HashSet<string>();

                for (int x = x0; x <= x1; x++)
                {
                    for (int y = y0; y <= y1; y++)
                    {
                        if (y < 0 || y >= maxT) continue;
                        int wx = ((x % maxT) + maxT) % maxT;
                        double left = Math.Round(x * 256.0 - ox);
                        double top = Math.Round(y * 256.0 - oy);
                        string tileKey = prefix + x + "_" + y;
                        neededKeys.Add(tileKey);

                        Image existingImg;
                        if (_activeTileImages.TryGetValue(tileKey, out existingImg))
                        {
                            Canvas.SetLeft(existingImg, left);
                            Canvas.SetTop(existingImg, top);
                        }
                        else
                        {
                            string localUri = _tiles.GetLocalTileRelativeUri(useDarkTiles, _zoom, wx, y);
                            if (localUri != null)
                            {
                                var img = new Image
                                {
                                    Width = 256,
                                    Height = 256,
                                    Stretch = Stretch.Fill,
                                    Source = new BitmapImage(new Uri(localUri)) { DecodePixelWidth = 256, DecodePixelHeight = 256 }
                                };
                                Canvas.SetLeft(img, left);
                                Canvas.SetTop(img, top);
                                TileLayerCanvas.Children.Add(img);
                                _activeTileImages[tileKey] = img;
                                _gpu.AnimateTileFadeIn(img);
                            }
                            else
                            {
                                string fetchKey = prefix + wx + "_" + y;
                                if (!_inFlightTiles.Contains(fetchKey))
                                {
                                    _inFlightTiles.Add(fetchKey);
                                    FetchTileAndRefreshAsync(useDarkTiles, _zoom, wx, y, fetchKey);
                                }
                            }
                        }
                    }
                }

                // Remove only tiles that scrolled off-screen (zero flicker for visible tiles!)
                var stale = _activeTileImages.Keys.Where(k => !neededKeys.Contains(k)).ToList();
                foreach (var k in stale)
                {
                    _activeTileImages[k].Source = null;
                    TileLayerCanvas.Children.Remove(_activeTileImages[k]);
                    _activeTileImages.Remove(k);
                }

                
                // Monochrome Topography Hillshade Overlay (online + offline DEM, scales cleanly past z13!)
                if (!_topoEnabled || _oledActive)
                {
                    TopoLayerCanvas.Visibility = Visibility.Collapsed;
                }
                else
                {
                    TopoLayerCanvas.Visibility = Visibility.Visible;
                    if (_lastTopoZoom != _zoom)
                    {
                        TopoLayerCanvas.Children.Clear();
                        _activeTopoImages.Clear();
                        _lastTopoZoom = _zoom;
                    }
                    int tz = Math.Min(_zoom, 13);
                    int zShift = _zoom - tz;
                    int tilePx = 256 << zShift;
                    int tMax = 1 << tz;
                    int tx0 = (int)Math.Floor(ox / tilePx);
                    int ty0 = (int)Math.Floor(oy / tilePx);
                    int tx1 = (int)Math.Floor((ox + w) / tilePx);
                    int ty1 = (int)Math.Floor((oy + h) / tilePx);
                    var neededTopo = new HashSet<string>();
                    for (int tx = tx0; tx <= tx1; tx++)
                    {
                        for (int ty = ty0; ty <= ty1; ty++)
                        {
                            if (ty < 0 || ty >= tMax) continue;
                            int wtx = ((tx % tMax) + tMax) % tMax;
                            double left = Math.Round(tx * (double)tilePx - ox);
                            double top = Math.Round(ty * (double)tilePx - oy);
                            string tpKey = _zoom + "_" + tx + "_" + ty;
                            neededTopo.Add(tpKey);
                            Image tpImg;
                            if (_activeTopoImages.TryGetValue(tpKey, out tpImg))
                            {
                                Canvas.SetLeft(tpImg, left);
                                Canvas.SetTop(tpImg, top);
                            }
                            else
                            {
                                string localHill = _tiles.GetCachedHillshadeTileUri(tz, wtx, ty);
                                if (localHill != null)
                                {
                                    tpImg = new Image { Width = tilePx, Height = tilePx, Stretch = Stretch.Fill, Source = new BitmapImage(new Uri(localHill)) { DecodePixelWidth = 256, DecodePixelHeight = 256 } };
                                    Canvas.SetLeft(tpImg, left);
                                    Canvas.SetTop(tpImg, top);
                                    TopoLayerCanvas.Children.Add(tpImg);
                                    _activeTopoImages[tpKey] = tpImg;
                                    _gpu.AnimateTileFadeIn(tpImg);
                                }
                                else
                                {
                                    string fKey = tz + "_" + wtx + "_" + ty;
                                    if (!_inFlightTopo.Contains(fKey))
                                    {
                                        _inFlightTopo.Add(fKey);
                                        FetchTopoTileAndShowAsync(tz, wtx, ty, _zoom, tpKey, fKey, tx, tilePx);
                                    }
                                }
                            }
                        }
                    }
                    var staleTp = _activeTopoImages.Keys.Where(k => !neededTopo.Contains(k)).ToList();
                    foreach (var k in staleTp)
                    {
                        _activeTopoImages[k].Source = null;
                        TopoLayerCanvas.Children.Remove(_activeTopoImages[k]);
                        _activeTopoImages.Remove(k);
                    }
                }

                // Live Amber Traffic Overlay (matching Android MonoBeam!)
                string ttKey = GetTomTomKey();
                bool showTraffic = !_oledActive && TrafficToggle.IsOn && !string.IsNullOrWhiteSpace(ttKey) && _zoom >= 8;
                if (!showTraffic)
                {
                    TrafficLayerCanvas.Visibility = Visibility.Collapsed;
                }
                else
                {
                    TrafficLayerCanvas.Visibility = Visibility.Visible;
                    if (_lastTrafficZoom != _zoom)
                    {
                        TrafficLayerCanvas.Children.Clear();
                        _activeTrafficImages.Clear();
                        _lastTrafficZoom = _zoom;
                    }
                    var neededTraffic = new HashSet<string>();
                    for (int x = x0; x <= x1; x++)
                    {
                        for (int y = y0; y <= y1; y++)
                        {
                            if (y < 0 || y >= maxT) continue;
                            int wx = ((x % maxT) + maxT) % maxT;
                            double left = Math.Round(x * 256.0 - ox);
                            double top = Math.Round(y * 256.0 - oy);
                            string tKey = _zoom + "_" + x + "_" + y;
                            neededTraffic.Add(tKey);

                            Image tImg;
                            if (_activeTrafficImages.TryGetValue(tKey, out tImg))
                            {
                                Canvas.SetLeft(tImg, left);
                                Canvas.SetTop(tImg, top);
                            }
                            else
                            {
                                string fKey = _zoom + "_" + wx + "_" + y;
                                if (!_inFlightTraffic.Contains(fKey))
                                {
                                    _inFlightTraffic.Add(fKey);
                                    FetchTrafficTileAndShowAsync(ttKey, _zoom, wx, y, tKey, fKey, x);
                                }
                            }
                        }
                    }
                    var staleT = _activeTrafficImages.Keys.Where(k => !neededTraffic.Contains(k)).ToList();
                    foreach (var k in staleT)
                    {
                        TrafficLayerCanvas.Children.Remove(_activeTrafficImages[k]);
                        _activeTrafficImages.Remove(k);
                    }
                }
            }

            var pts = new PointCollection();
            if (_currentRoute != null && _currentRoute.Points != null && _currentRoute.Points.Count >= 2)
            {
                // Exact viewport-clipped route polyline: preserves 100% of every local road curve & intersection
                // even on 1000+ km routes, while clipping off-screen segments cleanly along the exact road angle!
                double minX = -320.0, maxX = w + 320.0;
                double minY = -320.0, maxY = h + 320.0;
                double prevAddX = double.NaN, prevAddY = double.NaN;
                var rawPts = _currentRoute.Points;
                double x0 = OfflineTileEngine.LonToTileXDouble(rawPts[0].Longitude, _zoom) * 256.0 - ox;
                double y0 = OfflineTileEngine.LatToTileYDouble(rawPts[0].Latitude, _zoom) * 256.0 - oy;
                for (int i = 1; i < rawPts.Count; i++)
                {
                    double x1 = OfflineTileEngine.LonToTileXDouble(rawPts[i].Longitude, _zoom) * 256.0 - ox;
                    double y1 = OfflineTileEngine.LatToTileYDouble(rawPts[i].Latitude, _zoom) * 256.0 - oy;
                    double cx0 = x0, cy0 = y0, cx1 = x1, cy1 = y1;
                    if (ClipSegmentToBox(ref cx0, ref cy0, ref cx1, ref cy1, minX, minY, maxX, maxY))
                    {
                        if (double.IsNaN(prevAddX) || Math.Abs(cx0 - prevAddX) > 0.6 || Math.Abs(cy0 - prevAddY) > 0.6)
                        {
                            pts.Add(new Point(cx0, cy0));
                            prevAddX = cx0;
                            prevAddY = cy0;
                        }
                        if (Math.Abs(cx1 - prevAddX) > 0.6 || Math.Abs(cy1 - prevAddY) > 0.6)
                        {
                            pts.Add(new Point(cx1, cy1));
                            prevAddX = cx1;
                            prevAddY = cy1;
                        }
                    }
                    x0 = x1;
                    y0 = y1;
                }
            }
            var casingPts = new PointCollection();
            for (int ci = 0; ci < pts.Count; ci++) casingPts.Add(pts[ci]);
            NativeRouteCasing.Points = casingPts;
            NativeRouteCasing.Stroke = new SolidColorBrush(_oledActive || _isDark ? Windows.UI.Color.FromArgb(224, 0, 0, 0) : Windows.UI.Color.FromArgb(224, 255, 255, 255));
            NativeRouteLine.Points = pts;
            if (_currentRoute != null && _currentRoute.Points != null && _currentRoute.Points.Count >= 2)
            {
                double firstLat = _currentRoute.Points[0].Latitude;
                if (_lastAnimatedRouteCount != _currentRoute.Points.Count || Math.Abs(_lastAnimatedRouteLat - firstLat) > 0.0001)
                {
                    _lastAnimatedRouteCount = _currentRoute.Points.Count;
                    _lastAnimatedRouteLat = firstLat;
                    _gpu.AnimateRouteReveal(NativeRouteCasing, NativeRouteLine);
                }
            }
            else
            {
                _lastAnimatedRouteCount = -1;
            }

            // True Vector Wireframe OLED Mode: draw razor-sharp native Direct2D <Polyline> roads over #000000
            if (_oledActive)
            {
                OledVectorCanvas.Children.Clear();
                double spanDeg = 360.0 / Math.Pow(2, _zoom) * 1.4;
                var vecWays = OfflineVectorCache.GetWaysInViewport(
                    _curLat - spanDeg, _curLon - spanDeg,
                    _curLat + spanDeg, _curLon + spanDeg, 160);
                if (vecWays.Count > 0)
                {
                    TileLayerCanvas.Visibility = Visibility.Collapsed;
                    OledVectorCanvas.Visibility = Visibility.Visible;
                    var majorBrush = new SolidColorBrush(Windows.UI.Color.FromArgb(255, 74, 74, 74));
                    var minorBrush = new SolidColorBrush(Windows.UI.Color.FromArgb(255, 36, 36, 36));
                    for (int wi = 0; wi < vecWays.Count; wi++)
                    {
                        var vecWay = vecWays[wi];
                        var wp = new PointCollection();
                        for (int pi = 0; pi < vecWay.Points.Count; pi++)
                        {
                            double vx = OfflineTileEngine.LonToTileXDouble(vecWay.Points[pi].Longitude, _zoom) * 256.0 - ox;
                            double vy = OfflineTileEngine.LatToTileYDouble(vecWay.Points[pi].Latitude, _zoom) * 256.0 - oy;
                            if (vx < -3000.0) vx = -3000.0; else if (vx > 3000.0) vx = 3000.0;
                            if (vy < -3000.0) vy = -3000.0; else if (vy > 3000.0) vy = 3000.0;
                            wp.Add(new Windows.Foundation.Point(vx, vy));
                        }
                        if (wp.Count >= 2)
                        {
                            OledVectorCanvas.Children.Add(new Windows.UI.Xaml.Shapes.Polyline
                            {
                                Points = wp,
                                Stroke = vecWay.IsMajor ? majorBrush : minorBrush,
                                StrokeThickness = vecWay.IsMajor ? 2.2 : 1.3,
                                StrokeLineJoin = PenLineJoin.Round
                            });
                        }
                    }
                }
                else
                {
                    OledVectorCanvas.Visibility = Visibility.Collapsed;
                    TileLayerCanvas.Visibility = Visibility.Visible;
                    TileLayerCanvas.Opacity = 0.35;
                }
            }
            else
            {
                if (OledVectorCanvas.Visibility == Visibility.Visible)
                {
                    OledVectorCanvas.Children.Clear();
                    OledVectorCanvas.Visibility = Visibility.Collapsed;
                }
                TileLayerCanvas.Visibility = Visibility.Visible;
            }

            double mx = OfflineTileEngine.LonToTileXDouble(_curLon, _zoom) * 256.0 - ox;
            double my = OfflineTileEngine.LatToTileYDouble(_curLat, _zoom) * 256.0 - oy;
            if (_navigating && NativeNavPuck != null)
            {
                if (NativeGpsHalo != null) { NativeGpsHalo.Visibility = Visibility.Collapsed; _gpu.StopGpsHaloPulse(NativeGpsHalo); }
                NativeGpsDot.Visibility = Visibility.Collapsed;
                NativeNavPuck.Visibility = Visibility.Visible;
                Canvas.SetLeft(NativeNavPuck, mx - 14.0);
                Canvas.SetTop(NativeNavPuck, my - 14.0);
                double navAng = 0.0;
                if (_currentRoute != null && _currentRoute.Points != null && _currentRoute.Points.Count >= 2)
                {
                    int nearIdx = 0;
                    double bestD2 = double.MaxValue;
                    for (int ri = 0; ri < _currentRoute.Points.Count; ri++)
                    {
                        double dLa = _currentRoute.Points[ri].Latitude - _curLat;
                        double dLo = _currentRoute.Points[ri].Longitude - _curLon;
                        double d2 = dLa * dLa + dLo * dLo;
                        if (d2 < bestD2) { bestD2 = d2; nearIdx = ri; }
                    }
                    int nextIdx = Math.Min(nearIdx + 1, _currentRoute.Points.Count - 1);
                    double dLonR = (_currentRoute.Points[nextIdx].Longitude - _currentRoute.Points[nearIdx].Longitude) * Math.PI / 180.0;
                    double lat1R = _currentRoute.Points[nearIdx].Latitude * Math.PI / 180.0;
                    double lat2R = _currentRoute.Points[nextIdx].Latitude * Math.PI / 180.0;
                    double by = Math.Sin(dLonR) * Math.Cos(lat2R);
                    double bx = Math.Cos(lat1R) * Math.Sin(lat2R) - Math.Sin(lat1R) * Math.Cos(lat2R) * Math.Cos(dLonR);
                    navAng = ((Math.Atan2(by, bx) * 180.0 / Math.PI) + 360.0) % 360.0;
                }
                if (NativeNavPuckArrow != null) _gpu.AnimatePuckRotation(NativeNavPuckArrow, navAng);
            }
            else
            {
                if (NativeNavPuck != null) NativeNavPuck.Visibility = Visibility.Collapsed;
                Canvas.SetLeft(NativeGpsDot, mx - 8.0);
                Canvas.SetTop(NativeGpsDot, my - 8.0);
                NativeGpsDot.Visibility = _oledActive ? Visibility.Collapsed : Visibility.Visible;
                if (NativeGpsHalo != null)
                {
                    if (_oledActive)
                    {
                        NativeGpsHalo.Visibility = Visibility.Collapsed;
                        _gpu.StopGpsHaloPulse(NativeGpsHalo);
                    }
                    else
                    {
                        Canvas.SetLeft(NativeGpsHalo, mx - 17.0);
                        Canvas.SetTop(NativeGpsHalo, my - 17.0);
                        NativeGpsHalo.Visibility = Visibility.Visible;
                        _gpu.StartGpsHaloPulse(NativeGpsHalo);
                    }
                }
            }
        }

        private async void FetchTileAndRefreshAsync(bool dark, int z, int x, int y, string key)
        {
            try
            {
                string cached = await _tiles.FetchAndCacheTileAsync(dark, z, x, y);
                if (cached != null && z == _zoom && dark == (_oledActive ? true : _isDark))
                {
                    await Dispatcher.RunAsync(CoreDispatcherPriority.Low, () => SyncMapStateToJs());
                }
            }
            catch { }
            finally
            {
                _inFlightTiles.Remove(key);
            }
        }


        private async void FetchTopoTileAndShowAsync(int tz, int wtx, int ty, int viewZoom, string tileKey, string fetchKey, int gridX, int tilePx)
        {
            try
            {
                string uri = await _tiles.FetchHillshadeTileAsync(tz, wtx, ty);
                if (uri != null && viewZoom == _zoom && _topoEnabled && !_oledActive)
                {
                    await Dispatcher.RunAsync(CoreDispatcherPriority.Low, () =>
                    {
                        if (_activeTopoImages.ContainsKey(tileKey) || viewZoom != _zoom || !_topoEnabled || _oledActive) return;
                        double w = NativeMapHost.ActualWidth > 0 ? NativeMapHost.ActualWidth : 360.0;
                        double h = NativeMapHost.ActualHeight > 0 ? NativeMapHost.ActualHeight : 600.0;
                        double ox = OfflineTileEngine.LonToTileXDouble(_viewLon, _zoom) * 256.0 - w / 2.0;
                        double oy = OfflineTileEngine.LatToTileYDouble(_viewLat, _zoom) * 256.0 - h / 2.0;
                        var img = new Image { Width = tilePx, Height = tilePx, Stretch = Stretch.Fill, Source = new BitmapImage(new Uri(uri)) { DecodePixelWidth = 256, DecodePixelHeight = 256 } };
                        Canvas.SetLeft(img, Math.Round(gridX * (double)tilePx - ox));
                        Canvas.SetTop(img, Math.Round(ty * (double)tilePx - oy));
                        TopoLayerCanvas.Children.Add(img);
                        _activeTopoImages[tileKey] = img;
                        _gpu.AnimateTileFadeIn(img);
                    });
                }
            }
            catch { }
            finally
            {
                _inFlightTopo.Remove(fetchKey);
            }
        }

        private async void FetchTrafficTileAndShowAsync(string key, int z, int x, int y, string tileKey, string fetchKey, int gridX)
        {
            try
            {
                string uri = await _tiles.FetchAmberTrafficTileAsync(key, z, x, y);
                if (uri != null && z == _zoom && !_oledActive && TrafficToggle.IsOn)
                {
                    await Dispatcher.RunAsync(CoreDispatcherPriority.Low, () =>
                    {
                        if (z != _zoom || _oledActive || !TrafficToggle.IsOn) return;
                        if (!_activeTrafficImages.ContainsKey(tileKey))
                        {
                            // Recompute live pixel origin at completion time so TomTom traffic locks pixel-for-pixel onto roads!
                            double curW = NativeMapHost.ActualWidth;
                            double curH = NativeMapHost.ActualHeight;
                            if (curW < 50 || curH < 50) return;
                            double curOx = OfflineTileEngine.LonToTileXDouble(_viewLon, _zoom) * 256.0 - curW / 2.0;
                            double curOy = OfflineTileEngine.LatToTileYDouble(_viewLat, _zoom) * 256.0 - curH / 2.0;
                            double liveLeft = Math.Round(gridX * 256.0 - curOx);
                            double liveTop = Math.Round(y * 256.0 - curOy);
                            var img = new Image
                            {
                                Width = 256,
                                Height = 256,
                                Stretch = Stretch.Fill,
                                UseLayoutRounding = true,
                                Source = new BitmapImage(new Uri(uri)) { DecodePixelWidth = 256, DecodePixelHeight = 256, CreateOptions = BitmapCreateOptions.IgnoreImageCache }
                            };
                            Canvas.SetLeft(img, liveLeft);
                            Canvas.SetTop(img, liveTop);
                            TrafficLayerCanvas.Children.Add(img);
                            _activeTrafficImages[tileKey] = img;
                            _gpu.AnimateTileFadeIn(img);
                        }
                    });
                }
            }
            catch { }
            finally
            {
                _inFlightTraffic.Remove(fetchKey);
            }
        }

        private static bool ClipSegmentToBox(ref double x0, ref double y0, ref double x1, ref double y1,
            double minX, double minY, double maxX, double maxY)
        {
            // Liang-Barsky exact line-rectangle clipping (preserves exact road entry/exit angle)
            double dx = x1 - x0;
            double dy = y1 - y0;
            double t0 = 0.0, t1 = 1.0;
            double[] p = { -dx, dx, -dy, dy };
            double[] q = { x0 - minX, maxX - x0, y0 - minY, maxY - y0 };
            for (int k = 0; k < 4; k++)
            {
                if (Math.Abs(p[k]) < 1e-9)
                {
                    if (q[k] < 0.0) return false;
                }
                else
                {
                    double r = q[k] / p[k];
                    if (p[k] < 0.0)
                    {
                        if (r > t1) return false;
                        if (r > t0) t0 = r;
                    }
                    else
                    {
                        if (r < t0) return false;
                        if (r < t1) t1 = r;
                    }
                }
            }
            double nx0 = x0 + t0 * dx;
            double ny0 = y0 + t0 * dy;
            double nx1 = x0 + t1 * dx;
            double ny1 = y0 + t1 * dy;
            x0 = nx0; y0 = ny0; x1 = nx1; y1 = ny1;
            return true;
        }

        private void NativeMap_SizeChanged(object sender, SizeChangedEventArgs e)
        {
            _gpu.UpdatePerspectiveContainer(MapPerspectiveContainer, MapPerspectiveHost);
            SyncMapStateToJs();
        }

        private double _pinchAccum = 1.0;
        private long _lastMapTapMs = 0;
        private Windows.Foundation.Point _lastMapTapPt;
        private bool _oneHandZoomActive = false;
        private bool _oneHandZoomDragged = false;
        private int _activeMapPointers = 0;

        private void ApplyLiveMapScale(double scale)
        {
            if (MapPinchScaleTransform != null)
            {
                MapPinchScaleTransform.ScaleX = scale;
                MapPinchScaleTransform.ScaleY = scale;
            }
        }

        private void NativeMap_PointerPressed(object sender, Windows.UI.Xaml.Input.PointerRoutedEventArgs e)
        {
            _activeMapPointers++;
            if (_activeMapPointers == 1)
            {
                long nowMs = TimelineService.NowUnixMs();
                var pt = e.GetCurrentPoint(NativeMapHost).Position;
                double ddx = pt.X - _lastMapTapPt.X;
                double ddy = pt.Y - _lastMapTapPt.Y;
                if (nowMs - _lastMapTapMs <= 380 && (ddx * ddx + ddy * ddy) <= (44.0 * 44.0))
                {
                    _oneHandZoomActive = true;
                    _oneHandZoomDragged = false;
                    _pinchAccum = 1.0;
                    _lastMapTapMs = 0;
                }
                else
                {
                    _oneHandZoomActive = false;
                    _oneHandZoomDragged = false;
                    _lastMapTapMs = nowMs;
                    _lastMapTapPt = pt;
                }
            }
            else
            {
                _oneHandZoomActive = false;
            }
        }

        private void NativeMap_PointerReleased(object sender, Windows.UI.Xaml.Input.PointerRoutedEventArgs e)
        {
            _activeMapPointers = Math.Max(0, _activeMapPointers - 1);
            if (_activeMapPointers == 0 && _oneHandZoomActive)
            {
                if (_oneHandZoomDragged)
                {
                    CommitPinchZoomAndReset();
                }
                _oneHandZoomActive = false;
            }
        }

        private void CommitPinchZoomAndReset()
        {
            if (_pinchAccum >= 1.24 && _zoom < 16) _zoom++;
            else if (_pinchAccum <= 0.80 && _zoom > 5) _zoom--;
            _pinchAccum = 1.0;
            ApplyLiveMapScale(1.0);
            SyncMapStateToJs();
        }

        private void NativeMap_ManipulationDelta(object sender, ManipulationDeltaRoutedEventArgs e)
        {
            if (_compassHeadingMode) DisableCompassHeadingMode();

            // 1. Google Maps-style One-Handed Double-Tap & Drag Zoom (drag DOWN = zoom in, UP = zoom out)
            if (_oneHandZoomActive)
            {
                double dragY = e.Delta.Translation.Y;
                if (Math.Abs(dragY) > 0.25)
                {
                    _oneHandZoomDragged = true;
                    double factor = Math.Pow(2.0, dragY / 140.0);
                    _pinchAccum = Math.Max(0.45, Math.Min(2.4, _pinchAccum * factor));
                    if (_pinchAccum >= 1.65 && _zoom < 16)
                    {
                        _zoom++;
                        _pinchAccum /= 2.0;
                        ApplyLiveMapScale(_pinchAccum);
                        SyncMapStateToJs();
                    }
                    else if (_pinchAccum <= 0.60 && _zoom > 5)
                    {
                        _zoom--;
                        _pinchAccum *= 2.0;
                        ApplyLiveMapScale(_pinchAccum);
                        SyncMapStateToJs();
                    }
                    else
                    {
                        ApplyLiveMapScale(_pinchAccum);
                    }
                }
                return;
            }

            // 2. Smooth 60 fps GPU Two-Finger Pinch-to-Zoom
            bool zoomedStep = false;
            bool scalingNow = e.Delta.Scale > 0 && Math.Abs(e.Delta.Scale - 1.0) > 0.002;
            if (scalingNow)
            {
                _pinchAccum = Math.Max(0.45, Math.Min(2.4, _pinchAccum * e.Delta.Scale));
                if (_pinchAccum >= 1.65 && _zoom < 16)
                {
                    _zoom++;
                    _pinchAccum /= 2.0;
                    zoomedStep = true;
                }
                else if (_pinchAccum <= 0.60 && _zoom > 5)
                {
                    _zoom--;
                    _pinchAccum *= 2.0;
                    zoomedStep = true;
                }
                ApplyLiveMapScale(_pinchAccum);
            }

            // 3. Smooth Pan (scaled cleanly by live pinch factor)
            double dx = e.Delta.Translation.X / Math.Max(0.5, _pinchAccum);
            double dy = e.Delta.Translation.Y / Math.Max(0.5, _pinchAccum);
            bool panned = Math.Abs(dx) > 0.1 || Math.Abs(dy) > 0.1;
            if (panned)
            {
                double cx = OfflineTileEngine.LonToTileXDouble(_viewLon, _zoom) * 256.0 - dx;
                double cy = OfflineTileEngine.LatToTileYDouble(_viewLat, _zoom) * 256.0 - dy;
                _viewLon = OfflineTileEngine.TileXToLon(cx / 256.0, _zoom);
                _viewLat = Math.Max(-85.0, Math.Min(85.0, OfflineTileEngine.TileYToLat(cy / 256.0, _zoom)));
            }

            if (zoomedStep || panned)
            {
                SyncMapStateToJs();
            }
        }

        private void NativeMap_ManipulationCompleted(object sender, ManipulationCompletedRoutedEventArgs e)
        {
            if (Math.Abs(_pinchAccum - 1.0) > 0.005)
            {
                CommitPinchZoomAndReset();
            }
            _oneHandZoomActive = false;
            _oneHandZoomDragged = false;
        }


        private async void DropMapPinAtPointAsync(Windows.Foundation.Point pt)
        {
            try
            {
                if (NativeMapHost == null || NativeMapHost.ActualWidth <= 0 || NativeMapHost.ActualHeight <= 0) return;
                double offsetX = pt.X - (NativeMapHost.ActualWidth / 2.0);
                double offsetY = pt.Y - (NativeMapHost.ActualHeight / 2.0);
                double tx = OfflineTileEngine.LonToTileXDouble(_viewLon, _zoom) * 256.0 + offsetX;
                double ty = OfflineTileEngine.LatToTileYDouble(_viewLat, _zoom) * 256.0 + offsetY;
                double pinLon = OfflineTileEngine.TileXToLon(tx / 256.0, _zoom);
                double pinLat = Math.Max(-85.0, Math.Min(85.0, OfflineTileEngine.TileYToLat(ty / 256.0, _zoom)));
                string label = string.Format(CultureInfo.InvariantCulture, "Dropped pin ({0:0.0000}, {1:0.0000})", pinLat, pinLon);
                _selectedPlace = new PlaceItem { Name = label, Lat = pinLat, Lon = pinLon };
                UpdateRouteModeButtons();
                RouteCard.Visibility = Visibility.Visible;
                _gpu.AnimatePanelEntrance(RouteCard, 28f);
                RouteTitleText.Text = label;
                RouteMetaText.Text = "Working out the best way there";
                _currentRoute = await _net.CalculateRouteAsync(RouteOriginLat(), RouteOriginLon(), pinLat, pinLon, _travelMode, GetTomTomKey());
                if (_currentRoute != null)
                {
                    SyncMapStateToJs();
                    RouteMetaText.Text = FormatDurationClean(_currentRoute.TotalDurationSeconds) + " · " + FormatDistanceClean(_currentRoute.TotalDistanceMeters) + " · " + _currentRoute.SourceLabel;
                }
                else RouteMetaText.Text = "Pin dropped · tap set home, set work, or Save";
            }
            catch { }
        }

        private void NativeMap_Holding(object sender, Windows.UI.Xaml.Input.HoldingRoutedEventArgs e)
        {
            if (e.HoldingState == Windows.UI.Input.HoldingState.Started)
            {
                DropMapPinAtPointAsync(e.GetPosition(NativeMapHost));
            }
        }

        private void NativeMap_RightTapped(object sender, Windows.UI.Xaml.Input.RightTappedRoutedEventArgs e)
        {
            DropMapPinAtPointAsync(e.GetPosition(NativeMapHost));
        }

        private string GetSyncRoomCode()
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            string raw = local.ContainsKey("SyncRoomCode") ? (local["SyncRoomCode"] as string ?? "") : "";
            var sb = new System.Text.StringBuilder();
            foreach (char c in raw.Trim().ToLowerInvariant())
            {
                if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') sb.Append(c);
            }
            return sb.ToString();
        }

        private void InitLanguageAndDynamicsUi()
        {
            DrivingDynamicsService.EnsureLoaded();
            _initializingLanguage = true;
            if (LanguageComboBox != null)
            {
                _filteredLanguages = new List<WorldLanguageItem>(DrivingDynamicsService.WorldLanguages);
                PopulateLanguageCombo(_filteredLanguages);
            }
            _initializingLanguage = false;
            ApplyUiLanguage();
            RefreshDrivingDynamicsUi();
        }

        private void ApplyUiLanguage()
        {
            try
            {
                if (TabMapLabel != null) TabMapLabel.Text = LocalizationService.T("map");
                if (TabOfflineLabel != null) TabOfflineLabel.Text = LocalizationService.T("offline");
                if (TabSavedLabel != null) TabSavedLabel.Text = LocalizationService.T("saved");
                if (TabSettingsLabel != null) TabSettingsLabel.Text = LocalizationService.T("settings");
                if (SearchBox != null) SearchBox.PlaceholderText = LocalizationService.T("where_to");
                if (StartNavBtn != null && !_navigating) StartNavBtn.Content = LocalizationService.T("start_nav");
                if (ModeDriveRadio != null) ModeDriveRadio.Content = LocalizationService.T("car");
                if (ModeBikeRadio != null) ModeBikeRadio.Content = LocalizationService.T("bike");
                if (ModeWalkRadio != null) ModeWalkRadio.Content = LocalizationService.T("walk");
                if (TlTabDayBtn != null) TlTabDayBtn.Content = LocalizationService.T("day");
                if (TlTabTripsBtn != null) TlTabTripsBtn.Content = LocalizationService.T("trips");
                if (TlTabInsightsBtn != null) TlTabInsightsBtn.Content = LocalizationService.T("insights");
                if (TlTabPlacesBtn != null) TlTabPlacesBtn.Content = LocalizationService.T("places");
                if (TlTabCitiesBtn != null) TlTabCitiesBtn.Content = LocalizationService.T("cities");
            }
            catch { }
        }

        private void RefreshDrivingDynamicsUi()
        {
            if (DynamicsStatusText != null)
            {
                DynamicsStatusText.Text = DrivingDynamicsService.BuildSummaryText();
            }
        }

        private void PopulateLanguageCombo(List<WorldLanguageItem> list)
        {
            if (LanguageComboBox == null) return;
            _initializingLanguage = true;
            LanguageComboBox.Items.Clear();
            string active = DrivingDynamicsService.SelectedLanguageCode;
            int selIdx = -1;
            for (int i = 0; i < list.Count; i++)
            {
                LanguageComboBox.Items.Add(list[i].DisplayLabel);
                if (string.Equals(list[i].Code, active, StringComparison.OrdinalIgnoreCase)) selIdx = i;
            }
            if (selIdx >= 0) LanguageComboBox.SelectedIndex = selIdx;
            else if (list.Count > 0) LanguageComboBox.SelectedIndex = 0;
            _initializingLanguage = false;
        }

        private void LanguageSearchBox_TextChanged(object sender, TextChangedEventArgs e)
        {
            string q = (LanguageSearchBox != null ? LanguageSearchBox.Text : "").Trim().ToLowerInvariant();
            if (string.IsNullOrEmpty(q))
                _filteredLanguages = new List<WorldLanguageItem>(DrivingDynamicsService.WorldLanguages);
            else
                _filteredLanguages = DrivingDynamicsService.WorldLanguages.Where(w =>
                    (w.NativeLabel ?? "").ToLowerInvariant().Contains(q) ||
                    (w.EnglishName ?? "").ToLowerInvariant().Contains(q) ||
                    (w.Code ?? "").ToLowerInvariant().Contains(q)).ToList();
            PopulateLanguageCombo(_filteredLanguages);
            if (LanguageComboBox != null) LanguageComboBox.Visibility = Visibility.Visible;
        }

        private void InitUniversalBluetoothBridge()
        {
            try
            {
                var local = ApplicationData.Current.LocalSettings.Values;
                bool autoConn = local.ContainsKey("BtBridgeAutoConnect") && (bool)local["BtBridgeAutoConnect"];
                if (BtBridgeAutoToggle != null) BtBridgeAutoToggle.IsOn = autoConn;
                _btBridgeAutoLoaded = true;

                BluetoothBridgeClient.Instance.StatusChanged += async () =>
                {
                    try
                    {
                        await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () =>
                        {
                            if (BtBridgeStatusText != null)
                                BtBridgeStatusText.Text = "status · " + BluetoothBridgeClient.Instance.LastStatus;
                        });
                    }
                    catch { }
                };

                if (autoConn)
                {
                    string lastId = local.ContainsKey("BtBridgeLastDeviceId") ? (local["BtBridgeLastDeviceId"] as string) : null;
                    var _ = Task.Run(async () => await BluetoothBridgeClient.Instance.ConnectAsync(lastId));
                }
            }
            catch { }
        }

        private void BtBridgeAutoToggle_Toggled(object sender, RoutedEventArgs e)
        {
            if (!_btBridgeAutoLoaded || BtBridgeAutoToggle == null) return;
            try { ApplicationData.Current.LocalSettings.Values["BtBridgeAutoConnect"] = BtBridgeAutoToggle.IsOn; } catch { }
        }

        private async void ScanBtBridges_Click(object sender, RoutedEventArgs e)
        {
            if (BtBridgeStatusText != null) BtBridgeStatusText.Text = "status · scanning all paired Android phones...";
            try
            {
                _discoveredBtBridges = await BluetoothBridgeClient.Instance.DiscoverBridgesAsync();
                if (BtBridgeDeviceCombo != null)
                {
                    BtBridgeDeviceCombo.Items.Clear();
                    foreach (var d in _discoveredBtBridges)
                        BtBridgeDeviceCombo.Items.Add(d.Name);
                    if (_discoveredBtBridges.Count > 0) BtBridgeDeviceCombo.SelectedIndex = 0;
                }
                if (BtBridgeStatusText != null)
                {
                    BtBridgeStatusText.Text = _discoveredBtBridges.Count > 0
                        ? ("status · found " + _discoveredBtBridges.Count + " paired bridge phone(s) — tap connect")
                        : "status · none found (pair in Bluetooth Settings & turn Bridge ON in MonoBeam Android)";
                }
            }
            catch (Exception ex)
            {
                if (BtBridgeStatusText != null) BtBridgeStatusText.Text = "status · scan error: " + ex.Message;
            }
        }

        private async void ConnectBtBridge_Click(object sender, RoutedEventArgs e)
        {
            string selectedId = null;
            if (BtBridgeDeviceCombo != null && BtBridgeDeviceCombo.SelectedIndex >= 0 && BtBridgeDeviceCombo.SelectedIndex < _discoveredBtBridges.Count)
                selectedId = _discoveredBtBridges[BtBridgeDeviceCombo.SelectedIndex].Id;

            if (BtBridgeStatusText != null) BtBridgeStatusText.Text = "status · connecting over Bluetooth RFCOMM...";
            bool ok = await BluetoothBridgeClient.Instance.ConnectAsync(selectedId);
            if (BtBridgeStatusText != null)
                BtBridgeStatusText.Text = "status · " + BluetoothBridgeClient.Instance.LastStatus;
            if (ok && BtBridgeStatusText != null) BtBridgeStatusText.Text = "status · connected to " + BluetoothBridgeClient.Instance.ConnectedDeviceName;
        }

        private void DisconnectBtBridge_Click(object sender, RoutedEventArgs e)
        {
            BluetoothBridgeClient.Instance.Disconnect();
            if (BtBridgeStatusText != null) BtBridgeStatusText.Text = "status · disconnected";
        }

        private void EcoModeToggle_Toggled(object sender, RoutedEventArgs e)
        {
            if (!_ecoModeLoaded || EcoModeToggle == null) return;
            _ecoModeEnabled = EcoModeToggle.IsOn;
            ApplicationData.Current.LocalSettings.Values["EcoRenderMode"] = _ecoModeEnabled;
            if (_ecoModeEnabled)
                _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, false);
            else if (_navigating && !_oledActive && !_hudActive)
                _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, true);
        }

        private void ToggleLanguagePicker_Click(object sender, RoutedEventArgs e)
        {
            if (LanguageComboBox == null) return;
            LanguageComboBox.Visibility = LanguageComboBox.Visibility == Visibility.Visible ? Visibility.Collapsed : Visibility.Visible;
        }

        private void LanguageComboBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            if (LanguageComboBox != null && LanguageComboBox.SelectedItem != null)
            {
                string lbl = LanguageComboBox.SelectedItem.ToString();
                if (LanguageCurrentTitleText != null) LanguageCurrentTitleText.Text = lbl;
                if (LanguageCurrentSubText != null) LanguageCurrentSubText.Text = lbl + " · map labels, voice & routing";
            }
            if (_initializingLanguage || LanguageComboBox == null) return;
            int idx = LanguageComboBox.SelectedIndex;
            if (idx >= 0 && idx < _filteredLanguages.Count)
            {
                DrivingDynamicsService.SelectedLanguageCode = _filteredLanguages[idx].Code;
                _audio.ApplySelectedLanguageVoice();
                ApplyUiLanguage();
            }
        }

        private void SelectKeepScreenOled_Click(object sender, RoutedEventArgs e) { if (KeepScreenComboBox != null) KeepScreenComboBox.SelectedIndex = 0; UpdateKeepScreenTabVisuals(0); }
        private void SelectKeepScreenAlways_Click(object sender, RoutedEventArgs e) { if (KeepScreenComboBox != null) KeepScreenComboBox.SelectedIndex = 1; UpdateKeepScreenTabVisuals(1); }
        private void SelectKeepScreenSystem_Click(object sender, RoutedEventArgs e) { if (KeepScreenComboBox != null) KeepScreenComboBox.SelectedIndex = 2; UpdateKeepScreenTabVisuals(2); }

        private void UpdateKeepScreenTabVisuals(int idx)
        {
            var activeFg = new SolidColorBrush(Color.FromArgb(255, 255, 176, 0));
            var idleFg = new SolidColorBrush(Color.FromArgb(255, 122, 128, 138));
            if (KeepScreenOledText != null) KeepScreenOledText.Foreground = idx == 0 ? activeFg : idleFg;
            if (KeepScreenAlwaysText != null) KeepScreenAlwaysText.Foreground = idx == 1 ? activeFg : idleFg;
            if (KeepScreenSystemText != null) KeepScreenSystemText.Foreground = idx == 2 ? activeFg : idleFg;
        }

        private void KeepScreenComboBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            if (KeepScreenComboBox == null) return;
            int idx = KeepScreenComboBox.SelectedIndex;
            if (idx >= 0 && idx <= 2) UpdateKeepScreenTabVisuals(idx);
            if (_initializingLanguage) return;
            if (idx >= 0 && idx <= 2)
            {
                _keepScreenOnMode = idx;
                ApplicationData.Current.LocalSettings.Values["KeepScreenOnMode"] = idx;
                UpdateDisplayRequestState();
            }
        }

        private void UpdateDisplayRequestState()
        {
            bool shouldKeepOn = (_keepScreenOnMode == 0 && (_oledActive || _hudActive)) || (_keepScreenOnMode == 1 && (_navigating || _oledActive || _hudActive));
            try
            {
                if (shouldKeepOn)
                {
                    if (_displayRequest == null)
                    {
                        _displayRequest = new DisplayRequest();
                        _displayRequest.RequestActive();
                    }
                    if (_oledActive || _hudActive) StartOledBurnInTimer();
                    else StopOledBurnInTimer();
                }
                else
                {
                    if (_displayRequest != null)
                    {
                        try { _displayRequest.RequestRelease(); } catch { }
                        _displayRequest = null;
                    }
                    StopOledBurnInTimer();
                }
            }
            catch { }
        }

        private void StartOledBurnInTimer()
        {
            if (_oledBurnInTimer == null)
            {
                _oledBurnInTimer = new DispatcherTimer();
                _oledBurnInTimer.Interval = TimeSpan.FromSeconds(45);
                _oledBurnInTimer.Tick += (s, ev) =>
                {
                    if (!_oledActive && !_hudActive) return;
                    double[] dx = new double[] { 0, 2, 2, 0, -2, -2, -2, 0 };
                    double[] dy = new double[] { 0, 0, 2, 2, 2, 0, -2, -2 };
                    _oledBurnInStep = (_oledBurnInStep + 1) % 8;
                    if (_oledActive && OledBurnInShift != null) { OledBurnInShift.X = dx[_oledBurnInStep]; OledBurnInShift.Y = dy[_oledBurnInStep]; }
                    if (_hudActive && HudBurnInShift != null) { HudBurnInShift.X = dx[_oledBurnInStep]; HudBurnInShift.Y = dy[_oledBurnInStep]; }
                };
            }
            if (!_oledBurnInTimer.IsEnabled) _oledBurnInTimer.Start();
        }

        private void StopOledBurnInTimer()
        {
            if (_oledBurnInTimer != null && _oledBurnInTimer.IsEnabled) _oledBurnInTimer.Stop();
            if (OledBurnInShift != null) { OledBurnInShift.X = 0; OledBurnInShift.Y = 0; }
            if (HudBurnInShift != null) { HudBurnInShift.X = 0; HudBurnInShift.Y = 0; }
        }

        private void ResetDynamics_Click(object sender, RoutedEventArgs e)
        {
            DrivingDynamicsService.Reset();
            RefreshDrivingDynamicsUi();
        }

        private async Task PublishDrivingDynamicsAsync()
        {
            try
            {
                string json = DrivingDynamicsService.ExportSyncJsonString();
                await BroadcastOfflineSyncAsync(json);
                string room = GetSyncRoomCode();
                if (!string.IsNullOrEmpty(room))
                {
                    using (var hc = new System.Net.Http.HttpClient())
                    {
                        var content = new System.Net.Http.StringContent(json, System.Text.Encoding.UTF8, "text/plain");
                        await hc.PostAsync("https://ntfy.sh/monobeam-sync-" + room, content);
                    }
                }
            }
            catch { }
        }

        private void SaveSyncRoom_Click(object sender, RoutedEventArgs e)
        {
            string raw = (SyncRoomBox != null ? SyncRoomBox.Text : "") ?? "";
            string cleanRoom = raw.Trim().ToLowerInvariant();
            ApplicationData.Current.LocalSettings.Values["SyncRoomCode"] = cleanRoom;
            if (SyncRoomActiveText != null) SyncRoomActiveText.Text = string.IsNullOrWhiteSpace(cleanRoom) ? "" : ("active: " + cleanRoom);
            StartSyncRoomPolling();
        }

        private void StartSyncRoomPolling()
        {
            string room = GetSyncRoomCode();
            if (_syncRoomTimer != null) { _syncRoomTimer.Stop(); _syncRoomTimer = null; }
            if (string.IsNullOrEmpty(room)) return;
            _syncLastSec = (long)(DateTime.UtcNow - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalSeconds - 5;
            _syncRoomTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(3.5) };
            _syncRoomTimer.Tick += async (s, e) => await PollSyncRoomAsync();
            _syncRoomTimer.Start();
        }

        private async Task PollSyncRoomAsync()
        {
            string room = GetSyncRoomCode();
            if (string.IsNullOrEmpty(room)) return;
            try
            {
                string url = "https://ntfy.sh/monobeam-sync-" + room + "/json?poll=1&since=" + _syncLastSec;
                string body = await _syncHttp.GetStringAsync(url);
                if (string.IsNullOrWhiteSpace(body)) return;
                var lines = body.Split(new[] { '\n', '\r' }, StringSplitOptions.RemoveEmptyEntries);
                foreach (var line in lines)
                {
                    JsonObject outer;
                    if (!JsonObject.TryParse(line, out outer)) continue;
                    string id = outer.ContainsKey("id") ? outer.GetNamedString("id", "") : "";
                    long t = outer.ContainsKey("time") ? (long)outer.GetNamedNumber("time", 0) : 0;
                    if (t > _syncLastSec) _syncLastSec = t;
                    if (!string.IsNullOrEmpty(id) && _syncSeenIds.Contains(id)) continue;
                    if (!string.IsNullOrEmpty(id)) _syncSeenIds.Add(id);
                    if (outer.GetNamedString("event", "") != "message") continue;
                    HandleIncomingSyncPayload(outer.GetNamedString("message", "{}"), "INTERNET");
                }
            }
            catch { }
        }


        private async Task StartOfflineSyncTransportsAsync()
        {
            // 1. Offline Local Hotspot / Wi-Fi LAN UDP listener (port 47891)
            try
            {
                if (_lanSyncSocket == null)
                {
                    _lanSyncSocket = new DatagramSocket();
                    _lanSyncSocket.MessageReceived += async (s, args) =>
                    {
                        try
                        {
                            using (var reader = args.GetDataReader())
                            {
                                uint len = reader.UnconsumedBufferLength;
                                if (len > 0)
                                {
                                    string msg = reader.ReadString(len);
                                    await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () => HandleIncomingSyncPayload(msg, "HOTSPOT"));
                                }
                            }
                        }
                        catch { }
                    };
                    await _lanSyncSocket.BindServiceNameAsync("47891");
                }
            }
            catch { }

            // 2. Offline Classic Bluetooth RFCOMM SPP listener
            try
            {
                if (_btSyncProvider == null)
                {
                    _btSyncProvider = await RfcommServiceProvider.CreateAsync(RfcommServiceId.SerialPort);
                    _btSyncListener = new StreamSocketListener();
                    _btSyncListener.ConnectionReceived += async (s, args) =>
                    {
                        try
                        {
                            using (var sock = args.Socket)
                            using (var reader = new DataReader(sock.InputStream))
                            {
                                reader.InputStreamOptions = InputStreamOptions.Partial;
                                uint loaded = await reader.LoadAsync(2048);
                                if (loaded > 0)
                                {
                                    string msg = reader.ReadString(loaded).Trim();
                                    await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () => HandleIncomingSyncPayload(msg, "BLUETOOTH"));
                                }
                            }
                        }
                        catch { }
                    };
                    await _btSyncListener.BindServiceNameAsync(_btSyncProvider.ServiceId.AsString());
                    _btSyncProvider.StartAdvertising(_btSyncListener);
                }
            }
            catch { }
        }

        private void HandleIncomingSyncPayload(string jsonStr, string transportLabel)
        {
            try
            {
                if (string.IsNullOrWhiteSpace(jsonStr) || !jsonStr.TrimStart().StartsWith("{")) return;
                JsonObject payload;
                if (!JsonObject.TryParse(jsonStr.Trim(), out payload)) return;
                string source = payload.GetNamedString("source", "");
                if (string.Equals(source, "Windows 10 Mobile", StringComparison.OrdinalIgnoreCase)) return;
                string action = payload.GetNamedString("action", "");
                string sid = payload.GetNamedString("sessionId", "");
                string dedupe = sid + ":" + action;
                if (!string.IsNullOrEmpty(sid) && _syncSeenSessionActions.Contains(dedupe)) return;
                if (!string.IsNullOrEmpty(sid)) _syncSeenSessionActions.Add(dedupe);

                if (action == "start")
                {
                    double lat = payload.GetNamedNumber("destLat", 0);
                    double lon = payload.GetNamedNumber("destLon", 0);
                    string dname = payload.GetNamedString("destName", "Destination");
                    if (lat != 0 || lon != 0)
                    {
                        _pendingHandoffSessionId = sid;
                        _pendingHandoffDestName = dname;
                        _pendingHandoffLat = lat;
                        _pendingHandoffLon = lon;
                        SyncHandoffSourceText.Text = "TRIP ON " + (string.IsNullOrEmpty(source) ? "OTHER DEVICE" : source.ToUpperInvariant()) + " · " + transportLabel;
                        SyncHandoffDestText.Text = dname;
                        SyncHandoffBanner.Visibility = Visibility.Visible;
                    }
                }
                else if (action == "end")
                {
                    SyncHandoffBanner.Visibility = Visibility.Collapsed;
                    if (_navigating)
                    {
                        _activeSyncSessionId = "";
                        StartStopNav_Click(this, new RoutedEventArgs());
                    }
                }
                else if (action == "dynamics")
                {
                    DrivingDynamicsService.MergeSyncJson(payload);
                    RefreshDrivingDynamicsUi();
                }
            }
            catch { }
        }

        private async Task BroadcastOfflineSyncAsync(string jsonStr)
        {
            // Local Hotspot / Wi-Fi LAN UDP broadcast
            try
            {
                using (var sock = new DatagramSocket())
                using (var stream = await sock.GetOutputStreamAsync(new HostName("255.255.255.255"), "47891"))
                using (var writer = new DataWriter(stream))
                {
                    writer.WriteString(jsonStr);
                    await writer.StoreAsync();
                }
            }
            catch { }

            // Classic Bluetooth RFCOMM SPP send to paired Android device
            try
            {
                string selector = RfcommDeviceService.GetDeviceSelector(RfcommServiceId.SerialPort);
                var services = await DeviceInformation.FindAllAsync(selector);
                foreach (var svcInfo in services)
                {
                    try
                    {
                        var rfcomm = await RfcommDeviceService.FromIdAsync(svcInfo.Id);
                        if (rfcomm == null) continue;
                        using (var sock = new StreamSocket())
                        {
                            await sock.ConnectAsync(rfcomm.ConnectionHostName, rfcomm.ConnectionServiceName, SocketProtectionLevel.BluetoothEncryptionAllowNullAuthentication);
                            using (var writer = new DataWriter(sock.OutputStream))
                            {
                                writer.WriteString(jsonStr + "\n");
                                await writer.StoreAsync();
                            }
                        }
                    }
                    catch { }
                }
            }
            catch { }
        }

        private async Task PublishSyncRoomAsync(string action, string sessionId, string destName, double lat, double lon)
        {
            string room = GetSyncRoomCode();
            try
            {
                var o = new JsonObject();
                o.SetNamedValue("action", JsonValue.CreateStringValue(action));
                o.SetNamedValue("source", JsonValue.CreateStringValue("Windows 10 Mobile"));
                o.SetNamedValue("sessionId", JsonValue.CreateStringValue(sessionId ?? ""));
                o.SetNamedValue("destName", JsonValue.CreateStringValue(destName ?? ""));
                o.SetNamedValue("destLat", JsonValue.CreateNumberValue(lat));
                o.SetNamedValue("destLon", JsonValue.CreateNumberValue(lon));
                o.SetNamedValue("mode", JsonValue.CreateStringValue("DRIVE"));
                string jsonStr = o.Stringify();
                var _off = BroadcastOfflineSyncAsync(jsonStr);
                if (!string.IsNullOrEmpty(room))
                {
                    var content = new StringContent(jsonStr, System.Text.Encoding.UTF8, "text/plain");
                    await _syncHttp.PostAsync("https://ntfy.sh/monobeam-sync-" + room, content);
                }
            }
            catch { }
        }

        private async void SyncHandoffKeepActive_Click(object sender, RoutedEventArgs e)
        {
            SyncHandoffBanner.Visibility = Visibility.Collapsed;
            var item = new PlaceItem { Name = _pendingHandoffDestName, Lat = _pendingHandoffLat, Lon = _pendingHandoffLon };
            TabMap_Click(this, new RoutedEventArgs());
            _selectedPlace = item;
            _activeSyncSessionId = _pendingHandoffSessionId;
            _viewLat = item.Lat;
            _viewLon = item.Lon;
            _zoom = 14;
            SyncMapStateToJs();
            RouteCard.Visibility = Visibility.Visible;
            RouteTitleText.Text = item.Name;
            RouteMetaText.Text = "Joining synced trip...";
            _currentRoute = await _net.CalculateRouteAsync(RouteOriginLat(), RouteOriginLon(), item.Lat, item.Lon, _travelMode, GetTomTomKey());
            if (_currentRoute != null)
            {
                SyncMapStateToJs();
                if (!_navigating)
                {
                    StartStopNav_Click(this, new RoutedEventArgs());
                }
            }
        }



        private void SearchIcon_Click(object sender, RoutedEventArgs e)
        {
            if (!string.IsNullOrWhiteSpace(SearchBox.Text))
            {
                SearchGo_Click(sender, e);
            }
            else
            {
                SearchBox.Focus(FocusState.Programmatic);
            }
        }

        private void OpenNearbyPopup_Holding(object sender, Windows.UI.Xaml.Input.HoldingRoutedEventArgs e)
        {
            if (e.HoldingState == Windows.UI.Input.HoldingState.Started)
            {
                NearbyQuickSearchOverlay.Visibility = Visibility.Visible;
            }
        }

        private void OpenNearbyPopup_RightTapped(object sender, Windows.UI.Xaml.Input.RightTappedRoutedEventArgs e)
        {
            NearbyQuickSearchOverlay.Visibility = Visibility.Visible;
        }

        private void CloseNearbyPopup_Click(object sender, RoutedEventArgs e)
        {
            NearbyQuickSearchOverlay.Visibility = Visibility.Collapsed;
        }

        private async void NearbyCategory_Click(object sender, RoutedEventArgs e)
        {
            var btn = sender as Button;
            string category = btn != null ? (btn.Tag as string ?? "Restaurants") : "Restaurants";
            NearbyQuickSearchOverlay.Visibility = Visibility.Collapsed;
            ShowMapStatus("Finding nearby " + category.ToLowerInvariant() + "...");
            try
            {
                string ttKey = GetTomTomKey();
                if (!string.IsNullOrWhiteSpace(ttKey))
                {
                    var ttRes = await _net.SearchNearbyTomTomAsync(category, _curLat, _curLon, ttKey);
                    if (ttRes != null && ttRes.Count > 0)
                    {
                        SearchResultsList.ItemsSource = ttRes;
                        SearchResultsList.Visibility = Visibility.Visible;
                        ShowMapStatus("Nearby " + category.ToLowerInvariant() + " (" + ttRes.Count + ")");
                        return;
                    }
                }
                string filter;
                switch (category.ToLowerInvariant())
                {
                    case "restaurants": filter = "[\"amenity\"~\"restaurant|fast_food|dhaba\"]"; break;
                    case "petrol": filter = "[\"amenity\"=\"fuel\"]"; break;
                    case "hotels": filter = "[\"tourism\"~\"hotel|guest_house|motel|hostel\"]"; break;
                    case "groceries": filter = "[\"shop\"~\"supermarket|convenience|greengrocer|general\"]"; break;
                    case "coffee": filter = "[\"amenity\"~\"cafe|coffee_shop\"]"; break;
                    case "restrooms": filter = "[\"amenity\"=\"toilets\"]"; break;
                    case "parking": filter = "[\"amenity\"=\"parking\"]"; break;
                    case "parks": filter = "[\"leisure\"=\"park\"]"; break;
                    case "atm": filter = "[\"amenity\"~\"atm|bank\"]"; break;
                    case "transit": filter = "[\"public_transport\"~\"station|stop_position\"]"; break;
                    default: filter = "[\"amenity\"~\"restaurant|cafe|atm|fuel\"]"; break;
                }
                int[] radii = new int[] { 1500, 5000, 15000 };
                var results = new List<PlaceItem>();
                foreach (int radius in radii)
                {
                    string q = string.Format(CultureInfo.InvariantCulture, "[out:json][timeout:10];(node{0}(around:{1},{2},{3});way{0}(around:{1},{2},{3}););out center 20;", filter, radius, _curLat, _curLon);
                    string url = "https://overpass-api.de/api/interpreter?data=" + Uri.EscapeDataString(q);
                    string body = await _syncHttp.GetStringAsync(url);
                    JsonObject root;
                    if (!JsonObject.TryParse(body, out root) || !root.ContainsKey("elements")) continue;
                    var elems = root.GetNamedArray("elements");
                    var scored = new List<Tuple<double, PlaceItem>>();
                    for (int i = 0; i < elems.Count; i++)
                    {
                        var el = elems.GetObjectAt((uint)i);
                        double lat = el.ContainsKey("lat") ? el.GetNamedNumber("lat", double.NaN) : double.NaN;
                        double lon = el.ContainsKey("lon") ? el.GetNamedNumber("lon", double.NaN) : double.NaN;
                        if ((double.IsNaN(lat) || double.IsNaN(lon)) && el.ContainsKey("center"))
                        {
                            var ctr = el.GetNamedObject("center");
                            lat = ctr.GetNamedNumber("lat", double.NaN);
                            lon = ctr.GetNamedNumber("lon", double.NaN);
                        }
                        if (double.IsNaN(lat) || double.IsNaN(lon)) continue;
                        double dLat = (lat - _curLat) * Math.PI / 180.0;
                        double dLon = (lon - _curLon) * Math.PI / 180.0;
                        double a = Math.Sin(dLat / 2) * Math.Sin(dLat / 2) + Math.Cos(_curLat * Math.PI / 180.0) * Math.Cos(lat * Math.PI / 180.0) * Math.Sin(dLon / 2) * Math.Sin(dLon / 2);
                        double dist = 2.0 * 6371000.0 * Math.Atan2(Math.Sqrt(a), Math.Sqrt(1.0 - a));
                        if (dist > 15000.0) continue;
                        string name = category;
                        if (el.ContainsKey("tags"))
                        {
                            var tags = el.GetNamedObject("tags");
                            if (tags.ContainsKey("name:en") && !string.IsNullOrWhiteSpace(tags.GetNamedString("name:en", ""))) name = tags.GetNamedString("name:en");
                            else if (tags.ContainsKey("name") && !string.IsNullOrWhiteSpace(tags.GetNamedString("name", ""))) name = tags.GetNamedString("name");
                        }
                        string distTxt = dist < 1000.0 ? (Math.Round(dist).ToString(CultureInfo.InvariantCulture) + " m") : string.Format(CultureInfo.InvariantCulture, "{0:0.0} km", dist / 1000.0);
                        scored.Add(Tuple.Create(dist, new PlaceItem { Name = name + " · " + distTxt, Lat = lat, Lon = lon }));
                    }
                    scored.Sort((x, y) => x.Item1.CompareTo(y.Item1));
                    foreach (var s in scored)
                    {
                        if (results.Count >= 8) break;
                        results.Add(s.Item2);
                    }
                    if (results.Count > 0) break;
                }
                if (results.Count > 0)
                {
                    SearchResultsList.ItemsSource = results;
                    SearchResultsList.Visibility = Visibility.Visible;
                    MapStatusPill.Visibility = Visibility.Collapsed;
                }
                else
                {
                    ShowMapStatus("No " + category.ToLowerInvariant() + " found within 15 km");
                }
            }
            catch
            {
                ShowMapStatus("Couldn't reach nearby search right now");
            }
        }

        private void SyncHandoffStandby_Click(object sender, RoutedEventArgs e)
        {
            SyncHandoffBanner.Visibility = Visibility.Collapsed;
        }

        private async void SyncHandoffEndAll_Click(object sender, RoutedEventArgs e)
        {
            SyncHandoffBanner.Visibility = Visibility.Collapsed;
            string sid = _pendingHandoffSessionId;
            _activeSyncSessionId = "";
            if (_navigating) StartStopNav_Click(this, new RoutedEventArgs());
            if (_navStartedAtMs > 0)
                {
                    double elSec = (TimelineService.NowUnixMs() - _navStartedAtMs) / 1000.0;
                    DrivingDynamicsService.FinishTripTelemetry(elSec);
                    RefreshDrivingDynamicsUi();
                    var _pubDyn = PublishDrivingDynamicsAsync();
                }
                await PublishSyncRoomAsync("end", sid, "", 0, 0);
        }

        private void NativeMap_DoubleTapped(object sender, DoubleTappedRoutedEventArgs e)
        {
            if (_oneHandZoomDragged) { _oneHandZoomDragged = false; return; }
            _zoom = Math.Min(16, _zoom + 1);
            SyncMapStateToJs();
        }

        private void ZoomIn_Click(object sender, RoutedEventArgs e)
        {
            _zoom = Math.Min(16, _zoom + 1);
            SyncMapStateToJs();
        }

        private void ZoomOut_Click(object sender, RoutedEventArgs e)
        {
            _zoom = Math.Max(5, _zoom - 1);
            SyncMapStateToJs();
        }

        private async void InitLocation()
        {
            ShowMapStatus("Finding where you are — just a moment");
            try
            {
                var access = await Geolocator.RequestAccessAsync();
                if (access == GeolocationAccessStatus.Allowed)
                {
                    _geolocator = new Geolocator { DesiredAccuracy = PositionAccuracy.Default, MovementThreshold = 8 };
                    _geolocator.PositionChanged += Geolocator_PositionChanged;
                    Geoposition pos = await _geolocator.GetGeopositionAsync(TimeSpan.FromMinutes(10), TimeSpan.FromSeconds(8));
                    UpdatePosition(pos.Coordinate);
                    _hasFirstLiveFix = true;
                    ApplicationData.Current.LocalSettings.Values["last_gps_lat"] = _curLat;
                    ApplicationData.Current.LocalSettings.Values["last_gps_lon"] = _curLon;
                    _viewLat = _curLat; _viewLon = _curLon; SyncMapStateToJs();
                    MapStatusPill.Visibility = Visibility.Collapsed;
                }
                else ShowMapStatus("Location permission is off");
            }
            catch { ShowMapStatus("Waiting for GPS signal"); }
        }

        private void ShowMapStatus(string msg)
        {
            MapStatusText.Text = msg;
            MapStatusPill.Visibility = Visibility.Visible;
        }

        private async void Geolocator_PositionChanged(Geolocator sender, PositionChangedEventArgs args)
        {
            await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () => UpdatePosition(args.Position.Coordinate));
        }

        private void UpdatePosition(Geocoordinate coord)
        {
            if (coord == null) return;
            double newLat = coord.Point.Position.Latitude;
            double newLon = coord.Point.Position.Longitude;
            if (double.IsNaN(newLat) || double.IsInfinity(newLat) || Math.Abs(newLat) > 90.0 ||
                double.IsNaN(newLon) || double.IsInfinity(newLon) || Math.Abs(newLon) > 180.0)
                return;
            double altRaw = coord.Point.Position.Altitude;
            if (!double.IsNaN(altRaw) && !double.IsInfinity(altRaw) && Math.Abs(altRaw) > 0.01)
            {
                _altitudeMeters = (int)Math.Round(altRaw);
                if (_topoEnabled && AltitudeBadgeText != null) AltitudeBadgeText.Text = "▲ " + _altitudeMeters.Value + " m";
            }
            double rawSpdMps = (coord.Speed.HasValue && !double.IsNaN(coord.Speed.Value) && !double.IsInfinity(coord.Speed.Value))
                ? Math.Max(0.0, coord.Speed.Value)
                : 0.0;
            _lastSpeedMps = rawSpdMps;
            double kmh = Math.Round(rawSpdMps * 3.6);

            // Hybrid indoor stability filter: reject wild GPS jumps when standing still or accuracy is poor
            if (_hasValidFix)
            {
                double acc = coord.Accuracy;
                if (acc > 120.0) return;
                double movedM = HaversineMeters(_curLat, _curLon, newLat, newLon);
                if (kmh < 3.0 && movedM < 15.0)
                {
                    // Standing still indoors — keep dot steady without wandering!
                    newLat = _curLat;
                    newLon = _curLon;
                }
            }
            if (_hasValidFix)
            {
                double moveCheck = HaversineMeters(_curLat, _curLon, newLat, newLon);
                if (moveCheck >= 3.0 && kmh >= 3.0)
                {
                    _lastHeadingDeg = ComputeBearingDeg(_curLat, _curLon, newLat, newLon);
                }
                else if (coord.Heading.HasValue && !double.IsNaN(coord.Heading.Value) && !double.IsInfinity(coord.Heading.Value))
                {
                    _lastHeadingDeg = coord.Heading.Value;
                }
                _prevFixLat = _curLat;
                _prevFixLon = _curLon;
            }
            _curLat = newLat;
            _curLon = newLon;
            if (NorthCompassRotate != null)
            {
                NorthCompassRotate.Angle = MapCompassTransform != null ? MapCompassTransform.Angle : -_lastHeadingDeg;
            }
            try
            {
                ApplicationData.Current.LocalSettings.Values["last_gps_lat"] = _curLat;
                ApplicationData.Current.LocalSettings.Values["last_gps_lon"] = _curLon;
            }
            catch { }
            if (!_hasFirstLiveFix)
            {
                _hasFirstLiveFix = true;
                _viewLat = _curLat;
                _viewLon = _curLon;
            }
            _hasValidFix = true;
            double dispSpd = _useMiles ? Math.Round(kmh * 0.621371) : kmh;
            string unitLbl = _useMiles ? "mph" : "km/h";
            bool over = _speedAlertEnabled && kmh > _speedLimitKmh;
            var ringBrush = new SolidColorBrush(over ? Color.FromArgb(255, 255, 90, 77) : Color.FromArgb(80, 255, 255, 255));
            var txtBrush = new SolidColorBrush(over ? Color.FromArgb(255, 255, 90, 77) : Colors.White);

            HomeSpeedValue.Text = dispSpd.ToString("0");
            if (LandscapeNavSpeedText != null) LandscapeNavSpeedText.Text = dispSpd.ToString("0") + " " + unitLbl;
            HomeSpeedUnit.Text = unitLbl;
            HomeSpeedValue.Foreground = txtBrush;
            HomeSpeedBadge.BorderBrush = ringBrush;

            OledSpeedValue.Text = dispSpd.ToString("0");
            OledSpeedUnit.Text = unitLbl;
            OledSpeedValue.Foreground = txtBrush;
            OledSpeedBadge.BorderBrush = ringBrush;
            if (HudSpeedValue != null)
            {
                HudSpeedValue.Text = dispSpd.ToString("0");
                HudSpeedValue.Foreground = txtBrush;
            }
            if (HudSpeedUnit != null) HudSpeedUnit.Text = unitLbl;
            if (HudSpeedLimitText != null)
            {
                int dispLim = _useMiles ? (int)Math.Round(_speedLimitKmh * 0.621371) : _speedLimitKmh;
                HudSpeedLimitText.Text = dispLim.ToString();
            }

            if (!_navigating)
            {
                OledEtaText.Text = dispSpd.ToString("0") + " " + unitLbl;
            }
            else if (_currentRoute != null && _selectedPlace != null)
            {
                UpdateLiveGuidance(_curLat, _curLon);
            }
            SyncMapStateToJs();
        }

        private void DisableCompassHeadingMode()
        {
            _compassHeadingMode = false;
            try
            {
                if (_compass != null) _compass.ReadingChanged -= Compass_ReadingChanged;
            }
            catch { }
            if (MapCompassTransform != null) MapCompassTransform.Angle = 0;
            if (GpsLocateIcon != null) { GpsLocateIcon.Text = "\uE81D"; GpsLocateIcon.Foreground = new SolidColorBrush(Colors.White); }
        }

        private void EnableCompassHeadingMode()
        {
            try
            {
                if (_compass == null) _compass = Compass.GetDefault();
                if (_compass == null)
                {
                    ShowMapStatus("Compass sensor unavailable");
                    return;
                }
                _compass.ReportInterval = Math.Max(_compass.MinimumReportInterval, (uint)120);
                _compass.ReadingChanged -= Compass_ReadingChanged;
                _compass.ReadingChanged += Compass_ReadingChanged;
                _compassHeadingMode = true;
                if (GpsLocateIcon != null) { GpsLocateIcon.Text = "\uE704"; GpsLocateIcon.Foreground = new SolidColorBrush(Color.FromArgb(255, 255, 176, 0)); }
                ShowMapStatus("Compass heading active (tap GPS to reset North)");
            }
            catch
            {
                ShowMapStatus("Compass heading unavailable");
            }
        }

        private async void Compass_ReadingChanged(Compass sender, CompassReadingChangedEventArgs args)
        {
            if (!_compassHeadingMode) return;
            double heading = args.Reading.HeadingTrueNorth ?? args.Reading.HeadingMagneticNorth;
            await Dispatcher.RunAsync(Windows.UI.Core.CoreDispatcherPriority.Normal, () =>
            {
                if (_compassHeadingMode && MapCompassTransform != null)
                    MapCompassTransform.Angle = -heading;
                if (NorthCompassRotate != null)
                    NorthCompassRotate.Angle = -heading;
            });
        }

        private async void LocateMe_Click(object sender, RoutedEventArgs e)
        {
            long nowMs = TimelineService.NowUnixMs();
            if (_compassHeadingMode)
            {
                DisableCompassHeadingMode();
                ShowMapStatus("North-up view");
                return;
            }
            if (nowMs - _lastLocateTapMs < 4000L)
            {
                _lastLocateTapMs = 0;
                EnableCompassHeadingMode();
                return;
            }
            _lastLocateTapMs = nowMs;
            ShowMapStatus("Locking onto your signal...");
            try
            {
                if (_geolocator != null)
                {
                    Geoposition pos = await _geolocator.GetGeopositionAsync(TimeSpan.FromSeconds(5), TimeSpan.FromSeconds(8));
                    UpdatePosition(pos.Coordinate);
                }
            }
            catch { }
            _zoom = 15;
            _viewLat = _curLat;
            _viewLon = _curLon;
            SyncMapStateToJs();
            ShowMapStatus(string.Format("You: {0:0.0000}, {1:0.0000} (tap again for compass)", _curLat, _curLon));
        }

        private void ToggleTopo_Click(object sender, RoutedEventArgs e)
        {
            _topoEnabled = !_topoEnabled;
            if (TopoToggleIcon != null) TopoToggleIcon.Foreground = new SolidColorBrush(_topoEnabled ? Color.FromArgb(255, 255, 176, 0) : Colors.White);
            if (AltitudeBadge != null) AltitudeBadge.Visibility = _topoEnabled ? Visibility.Visible : Visibility.Collapsed;
            if (AltitudeBadgeText != null) AltitudeBadgeText.Text = _altitudeMeters.HasValue ? ("▲ " + _altitudeMeters.Value + " m") : "▲ topo";
            ApplyThemeAndLoadMap();
            ApplyOrientationChrome();
        }

        private void ToggleTheme_Click(object sender, RoutedEventArgs e)
        {
            _isDark = !_isDark;
            DarkThemeToggle.IsOn = _isDark;
            ApplicationData.Current.LocalSettings.Values["DarkTheme"] = _isDark;
            ApplyThemeAndLoadMap();
        }

        private void DarkThemeToggle_Toggled(object sender, RoutedEventArgs e)
        {
            if (_isDark == DarkThemeToggle.IsOn) return;
            _isDark = DarkThemeToggle.IsOn;
            ApplicationData.Current.LocalSettings.Values["DarkTheme"] = _isDark;
            ApplyThemeAndLoadMap();
        }

        private void TravelModeRadio_Checked(object sender, RoutedEventArgs e)
        {
            var rb = sender as RadioButton;
            if (rb != null) _travelMode = (rb == ModeBikeRadio) ? "Motorcycle" : ((rb == ModeWalkRadio) ? "Walk" : "Drive");
        }

        private void SelectVoiceBoth_Click(object sender, RoutedEventArgs e) { if (VoiceBothRadio != null) VoiceBothRadio.IsChecked = true; UpdateVoiceSquareVisuals(0); }
        private void SelectVoiceChimes_Click(object sender, RoutedEventArgs e) { if (VoiceChimesRadio != null) VoiceChimesRadio.IsChecked = true; UpdateVoiceSquareVisuals(1); }
        private void SelectVoiceMuted_Click(object sender, RoutedEventArgs e) { if (VoiceMutedRadio != null) VoiceMutedRadio.IsChecked = true; UpdateVoiceSquareVisuals(2); }

        private void UpdateVoiceSquareVisuals(int idx)
        {
            var activeSq = new SolidColorBrush(Colors.White);
            var idleSq = new SolidColorBrush(Color.FromArgb(255, 74, 79, 87));
            var activeTxt = new SolidColorBrush(Colors.White);
            var idleTxt = new SolidColorBrush(Color.FromArgb(255, 122, 128, 138));
            if (VoiceBothSquare != null) VoiceBothSquare.Background = idx == 0 ? activeSq : idleSq;
            if (VoiceBothLabel != null) VoiceBothLabel.Foreground = idx == 0 ? activeTxt : idleTxt;
            if (VoiceChimesSquare != null) VoiceChimesSquare.Background = idx == 1 ? activeSq : idleSq;
            if (VoiceChimesLabel != null) VoiceChimesLabel.Foreground = idx == 1 ? activeTxt : idleTxt;
            if (VoiceMutedSquare != null) VoiceMutedSquare.Background = idx == 2 ? activeSq : idleSq;
            if (VoiceMutedLabel != null) VoiceMutedLabel.Foreground = idx == 2 ? activeTxt : idleTxt;
        }

        private void VoiceModeRadio_Checked(object sender, RoutedEventArgs e)
        {
            if (_audio == null) return;
            _voiceModeIdx = (VoiceMutedRadio != null && VoiceMutedRadio.IsChecked == true) ? 2 : ((VoiceChimesRadio != null && VoiceChimesRadio.IsChecked == true) ? 1 : 0);
            _audio.Muted = (_voiceModeIdx == 2);
            _audio.ChimesOnly = (_voiceModeIdx == 1);
            string vGlyph = _voiceModeIdx == 0 ? "\uE767" : (_voiceModeIdx == 1 ? "\uEA8F" : "\uE74F");
            if (QuickMuteIcon != null) QuickMuteIcon.Text = vGlyph;
            if (LandscapeVoiceIcon != null) LandscapeVoiceIcon.Text = vGlyph;
            if (ActiveNavVoiceIcon != null) ActiveNavVoiceIcon.Glyph = vGlyph;
        }

        private void QuickMute_Click(object sender, RoutedEventArgs e)
        {
            _voiceModeIdx = (_voiceModeIdx + 1) % 3;
            _audio.Muted = (_voiceModeIdx == 2);
            _audio.ChimesOnly = (_voiceModeIdx == 1);
            string vGlyph = _voiceModeIdx == 0 ? "\uE767" : (_voiceModeIdx == 1 ? "\uEA8F" : "\uE74F");
            if (QuickMuteIcon != null) QuickMuteIcon.Text = vGlyph;
            if (LandscapeVoiceIcon != null) LandscapeVoiceIcon.Text = vGlyph;
            if (VoiceBothRadio != null) VoiceBothRadio.IsChecked = (_voiceModeIdx == 0);
            if (VoiceChimesRadio != null) VoiceChimesRadio.IsChecked = (_voiceModeIdx == 1);
            if (VoiceMutedRadio != null) VoiceMutedRadio.IsChecked = (_voiceModeIdx == 2);
            UpdateVoiceSquareVisuals(_voiceModeIdx);
        }

        private void SelectUnitKm_Click(object sender, RoutedEventArgs e)
        {
            if (UnitKmRadio != null) UnitKmRadio.IsChecked = true;
            UpdateUnitPillVisuals();
        }

        private void SelectUnitMi_Click(object sender, RoutedEventArgs e)
        {
            if (UnitMiRadio != null) UnitMiRadio.IsChecked = true;
            UpdateUnitPillVisuals();
        }

        private void UpdateUnitPillVisuals()
        {
            var activeBg = new SolidColorBrush(Colors.White);
            var idleBg = new SolidColorBrush(Color.FromArgb(255, 18, 21, 26));
            var activeFg = new SolidColorBrush(Colors.Black);
            var idleFg = new SolidColorBrush(Color.FromArgb(255, 122, 128, 138));
            if (UnitKmPill != null) UnitKmPill.Background = _useMiles ? idleBg : activeBg;
            if (UnitKmPillText != null) UnitKmPillText.Foreground = _useMiles ? idleFg : activeFg;
            if (UnitMiPill != null) UnitMiPill.Background = _useMiles ? activeBg : idleBg;
            if (UnitMiPillText != null) UnitMiPillText.Foreground = _useMiles ? activeFg : idleFg;
            if (SpeedLimitSubText != null) SpeedLimitSubText.Text = "highlight speed above " + _speedLimitKmh + (_useMiles ? " mph" : " km/h");
        }

        private void UnitRadio_Checked(object sender, RoutedEventArgs e)
        {
            _useMiles = (UnitMiRadio != null && UnitMiRadio.IsChecked == true);
            string u = _useMiles ? "mph" : "km/h";
            if (HomeSpeedUnit != null) HomeSpeedUnit.Text = u;
            if (OledSpeedUnit != null) OledSpeedUnit.Text = u;
            UpdateUnitPillVisuals();
        }

        private void SpeedAlertToggle_Toggled(object sender, RoutedEventArgs e) { _speedAlertEnabled = SpeedAlertToggle.IsOn; }
        private void SpeedLimitSlider_ValueChanged(object sender, Windows.UI.Xaml.Controls.Primitives.RangeBaseValueChangedEventArgs e)
        {
            _speedLimitKmh = (int)e.NewValue;
            if (SpeedLimitSubText != null) SpeedLimitSubText.Text = "highlight speed above " + _speedLimitKmh + (_useMiles ? " mph" : " km/h");
        }

        private void RefreshOffline_Click(object sender, RoutedEventArgs e) { ShowOfflineLevel(_offlineLevel); }
        private void WifiAutoUpdateToggle_Toggled(object sender, RoutedEventArgs e) { ApplicationData.Current.LocalSettings.Values["WifiAutoUpdate"] = WifiAutoUpdateToggle.IsOn; }

        private void ResetNorth_Click(object sender, RoutedEventArgs e)
        {
            DisableCompassHeadingMode();
            if (MapCompassTransform != null) MapCompassTransform.Angle = 0;
            if (NorthCompassRotate != null) NorthCompassRotate.Angle = 0;
            _viewLat = _curLat;
            _viewLon = _curLon;
            SyncMapStateToJs();
        }

        private void DismissSearchDropdown()
        {
            _searchSeq++;
            try { _searchDebounceTimer?.Stop(); } catch { }
            if (SearchResultsList != null)
            {
                SearchResultsList.Visibility = Visibility.Collapsed;
                SearchResultsList.SelectedItem = null;
            }
        }

        private void SearchBox_TextChanged(object sender, TextChangedEventArgs e)
        {
            if (_navigating || SearchBarPanel == null || SearchBarPanel.Visibility != Visibility.Visible)
            {
                DismissSearchDropdown();
                return;
            }
            string q = (SearchBox != null ? SearchBox.Text : "").Trim();
            if (q.Length < 3)
            {
                DismissSearchDropdown();
                return;
            }
            if (_searchDebounceTimer == null)
            {
                _searchDebounceTimer = new DispatcherTimer();
                _searchDebounceTimer.Interval = TimeSpan.FromMilliseconds(350);
                _searchDebounceTimer.Tick += async (s, ev) =>
                {
                    _searchDebounceTimer.Stop();
                    if (!_navigating && SearchBarPanel != null && SearchBarPanel.Visibility == Visibility.Visible &&
                        SearchBox != null && SearchBox.Text.Trim().Length >= 3)
                        await RunSearchAsync();
                };
            }
            _searchDebounceTimer.Stop();
            _searchDebounceTimer.Start();
        }

        private async void SearchBox_KeyDown(object sender, KeyRoutedEventArgs e) { if (e.Key == Windows.System.VirtualKey.Enter) await RunSearchAsync(); }
        private async void SearchGo_Click(object sender, RoutedEventArgs e) { await RunSearchAsync(); }

        private async System.Threading.Tasks.Task RunSearchAsync()
        {
            if (_navigating || SearchBarPanel == null || SearchBarPanel.Visibility != Visibility.Visible)
            {
                DismissSearchDropdown();
                return;
            }
            int seq = ++_searchSeq;
            var items = await _net.SearchAsync(SearchBox.Text, _curLat, _curLon, GetTomTomKey());
            if (seq != _searchSeq || _navigating || SearchBarPanel == null || SearchBarPanel.Visibility != Visibility.Visible)
            {
                SearchResultsList.Visibility = Visibility.Collapsed;
                return;
            }
            SearchResultsList.ItemsSource = items;
            SearchResultsList.Visibility = items.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        }

        private static readonly string[] BuiltInOfflineSearchPlaces = new string[]
        {
            // Nearby essential places
            "Petrol pump", "Fuel", "Gas station", "CNG pump", "EV charging",
            "Hospital", "Clinic", "Pharmacy", "Medical store", "Doctor",
            "Restaurant", "Food", "Cafe", "Coffee", "Bakery", "Hotel",
            "ATM", "Bank", "Parking", "Bus stop", "Bus stand",
            "Railway station", "Train station", "Airport", "Metro station",
            "Police station", "Post office", "Temple", "Mall", "Market",
            "Supermarket", "School", "College", "University", "Park", "Cinema",
            // Maharashtra & major Indian cities
            "Chhatrapati Sambhajinagar", "Aurangabad", "Pune", "Mumbai", "Nashik",
            "Nagpur", "Jalna", "Kolhapur", "Solapur", "Satara", "Sangli",
            "Ahmednagar", "Jalgaon", "Dhule", "Nanded", "Latur", "Akola",
            "Amravati", "Thane", "Navi Mumbai", "Kalyan", "Panvel",
            "Shirdi", "Lonavala", "Mahabaleshwar", "Alibaug", "Ratnagiri",
            "Goa", "Panaji", "New Delhi", "Delhi", "Bengaluru", "Bangalore",
            "Hyderabad", "Chennai", "Kolkata", "Ahmedabad", "Surat", "Vadodara",
            "Jaipur", "Udaipur", "Indore", "Bhopal", "Lucknow", "Chandigarh",
            "Kochi", "Mysuru", "Mysore", "Coimbatore", "Visakhapatnam", "Patna"
        };

        private List<string> LoadRecentSearches()
        {
            var raw = ApplicationData.Current.LocalSettings.Values["recent_searches"] as string;
            if (string.IsNullOrWhiteSpace(raw)) return new List<string>();
            return raw.Split(new[] { '|' }, StringSplitOptions.RemoveEmptyEntries).Take(10).ToList();
        }

        private void SaveRecentSearch(string query)
        {
            if (string.IsNullOrWhiteSpace(query)) return;
            var list = LoadRecentSearches();
            list.RemoveAll(x => string.Equals(x, query, StringComparison.OrdinalIgnoreCase));
            list.Insert(0, query.Trim());
            if (list.Count > 10) list = list.Take(10).ToList();
            ApplicationData.Current.LocalSettings.Values["recent_searches"] = string.Join("|", list);
        }

        private void OpenQuickVoiceFallback(string subtitle)
        {
            QuickVoiceSubtitle.Text = subtitle;
            var recents = LoadRecentSearches();
            if (recents.Count > 0)
            {
                QuickRecentsList.ItemsSource = recents;
                QuickRecentsHeader.Visibility = Visibility.Visible;
                QuickRecentsList.Visibility = Visibility.Visible;
            }
            else
            {
                QuickRecentsHeader.Visibility = Visibility.Collapsed;
                QuickRecentsList.Visibility = Visibility.Collapsed;
            }
            QuickVoiceOverlay.Visibility = Visibility.Visible;
        }

        private void CloseQuickVoice_Click(object sender, RoutedEventArgs e)
        {
            QuickVoiceOverlay.Visibility = Visibility.Collapsed;
        }

        private async void QuickSearchPlace_Click(object sender, RoutedEventArgs e)
        {
            QuickVoiceOverlay.Visibility = Visibility.Collapsed;
            var btn = sender as Button;
            var place = btn != null ? (btn.Tag as string ?? "") : "";
            if (!string.IsNullOrWhiteSpace(place)) await ExecuteVoicePlaceSearchAsync(place, speakConfirmation: true);
        }

        private async void QuickRecentsList_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            var q = QuickRecentsList.SelectedItem as string;
            if (string.IsNullOrWhiteSpace(q)) return;
            QuickRecentsList.SelectedItem = null;
            QuickVoiceOverlay.Visibility = Visibility.Collapsed;
            await ExecuteVoicePlaceSearchAsync(q, speakConfirmation: true);
        }

        private async System.Threading.Tasks.Task ExecuteVoicePlaceSearchAsync(string query, bool speakConfirmation)
        {
            string clean = (query ?? "").Trim();
            if (string.IsNullOrWhiteSpace(clean)) return;
            SaveRecentSearch(clean);
            SearchBox.Text = clean;
            await RunSearchAsync();

            if (speakConfirmation)
            {
                var foundList = SearchResultsList.ItemsSource as List<PlaceItem>;
                if (foundList != null && foundList.Count > 0)
                {
                    string topName = foundList[0].Name;
                    ShowMapStatus("Found " + topName);
                    await _audio.SpeakAsync("Found " + topName + ".", "mb_route_ready.wav");
                }
                else
                {
                    ShowMapStatus("Couldn't find " + clean);
                    await _audio.SpeakAsync("Couldn't find " + clean + ". Try typing the place name.", "mb_reroute.wav");
                }
            }
        }

        private async void VoiceSearch_Click(object sender, RoutedEventArgs e)
        {
            // Strictly for PLACE SEARCH ONLY — 100% local grammar bundled inside APPX
            try
            {
                var phrases = new List<string>(BuiltInOfflineSearchPlaces);
                foreach (var sp in _savedPlaces)
                {
                    if (!string.IsNullOrWhiteSpace(sp.Name) && !phrases.Contains(sp.Name)) phrases.Add(sp.Name);
                }
                foreach (var r in LoadRecentSearches())
                {
                    if (!string.IsNullOrWhiteSpace(r) && !phrases.Contains(r)) phrases.Add(r);
                }

                ShowMapStatus("Listening offline... say a place to search");
                using (var recognizer = new SpeechRecognizer())
                {
                    recognizer.Constraints.Clear();
                    recognizer.Constraints.Add(new SpeechRecognitionListConstraint(phrases, "monobeam_places"));
                    recognizer.Timeouts.InitialSilenceTimeout = TimeSpan.FromSeconds(4);
                    recognizer.Timeouts.BabbleTimeout = TimeSpan.FromSeconds(2);
                    recognizer.Timeouts.EndSilenceTimeout = TimeSpan.FromSeconds(1.2);

                    var compilation = await recognizer.CompileConstraintsAsync();
                    if (compilation.Status != SpeechRecognitionResultStatus.Success)
                    {
                        OpenQuickVoiceFallback("Offline speech engine unavailable — tap a nearby place or recent search:");
                        return;
                    }

                    SpeechRecognitionResult result = await recognizer.RecognizeAsync();
                    if (result != null && result.Status == SpeechRecognitionResultStatus.Success && !string.IsNullOrWhiteSpace(result.Text))
                    {
                        ShowMapStatus("Searching " + result.Text + "...");
                        await ExecuteVoicePlaceSearchAsync(result.Text, speakConfirmation: true);
                    }
                    else
                    {
                        OpenQuickVoiceFallback("Didn't catch that place — tap a nearby place or recent search:");
                    }
                }
            }
            catch
            {
                OpenQuickVoiceFallback("Offline speech not enabled on this Lumia — tap a nearby place or recent search:");
            }
        }

        private async void SearchResultsList_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            PlaceItem item = SearchResultsList.SelectedItem as PlaceItem;
            if (item == null) return;
            _selectedPlace = item;
            SaveRecentSearch(item.Name);
            DismissSearchDropdown();
            try
            {
                SearchBox.IsEnabled = false;
                SearchBox.IsEnabled = true;
                StartNavBtn.Focus(FocusState.Programmatic);
                Windows.UI.ViewManagement.InputPane.GetForCurrentView().TryHide();
            }
            catch { }
            UpdateRouteModeButtons();
            RouteCard.Visibility = Visibility.Visible;
            RouteTitleText.Text = item.Name;
            RouteMetaText.Text = "Working out the best way there";

            _waypoints.Clear();
            await LoadRouteOptionsAndRenderAsync(item.Lat, item.Lon);
            if (_currentRoute == null) RouteMetaText.Text = "Couldn't find a route right now. Check your connection.";
        }

        private string FormatDistanceClean(double meters)
        {
            if (_useMiles)
            {
                double mi = meters / 1609.344;
                if (mi < 0.25) return Math.Round(meters * 3.28084) + " ft";
                if (mi < 10.0) return string.Format(CultureInfo.InvariantCulture, "{0:0.0} mi", mi);
                return Math.Round(mi).ToString(CultureInfo.InvariantCulture) + " mi";
            }
            if (meters < 1000.0) return (Math.Round(meters / 10.0) * 10.0).ToString("0", CultureInfo.InvariantCulture) + " m";
            double km = meters / 1000.0;
            if (km < 10.0) return string.Format(CultureInfo.InvariantCulture, "{0:0.0} km", km);
            return Math.Round(km).ToString(CultureInfo.InvariantCulture) + " km";
        }

        private double RouteOriginLat() { return _customStartPlace != null ? _customStartPlace.Lat : _curLat; }
        private double RouteOriginLon() { return _customStartPlace != null ? _customStartPlace.Lon : _curLon; }

        private void ToggleStartInput_Click(object sender, RoutedEventArgs e)
        {
            StartLocationPanel.Visibility = StartLocationPanel.Visibility == Visibility.Visible ? Visibility.Collapsed : Visibility.Visible;
        }

        private async void SetCustomStart_Click(object sender, RoutedEventArgs e)
        {
            string q = StartLocationBox.Text.Trim();
            if (string.IsNullOrWhiteSpace(q)) return;
            try
            {
                StartLocationBox.IsEnabled = false;
                StartLocationBox.IsEnabled = true;
                Windows.UI.ViewManagement.InputPane.GetForCurrentView().TryHide();
            }
            catch { }
            StartLocationLabel.Text = "Finding " + q + "...";
            var hits = await _net.SearchAsync(q, _curLat, _curLon, GetTomTomKey());
            if (hits.Count > 0)
            {
                _customStartPlace = hits[0];
                StartLocationLabel.Text = "From: " + _customStartPlace.Name;
                StartLocationPanel.Visibility = Visibility.Collapsed;
            if (OledToggleBtn != null) OledToggleBtn.Visibility = Visibility.Collapsed;
            if (HudToggleBtn != null) HudToggleBtn.Visibility = Visibility.Collapsed;
            if (QuickMuteBtn != null) QuickMuteBtn.Visibility = Visibility.Collapsed;
                await RecalculateActiveRouteAsync();
            }
            else
            {
                StartLocationLabel.Text = "Couldn't find " + q + " (using GPS)";
            }
        }

        private async void ResetStartToGps_Click(object sender, RoutedEventArgs e)
        {
            _customStartPlace = null;
            StartLocationBox.Text = "";
            StartLocationLabel.Text = "From: Your location";
            StartLocationPanel.Visibility = Visibility.Collapsed;
            await RecalculateActiveRouteAsync();
        }

        private async Task RecalculateActiveRouteAsync()
        {
            if (_selectedPlace == null) return;
            RouteMetaText.Text = "Working out the best way there...";
            await LoadRouteOptionsAndRenderAsync(_selectedPlace.Lat, _selectedPlace.Lon);
            if (_currentRoute == null)
            {
                RouteMetaText.Text = "Couldn't find a route right now.";
            }
        }

        private void UpdateRouteModeButtons()
        {
            var activeBg = new SolidColorBrush(Color.FromArgb(255, 31, 35, 41));
            var activeBorder = new SolidColorBrush(Color.FromArgb(255, 255, 176, 0));
            var idleBg = new SolidColorBrush(Color.FromArgb(255, 26, 29, 34));
            var idleBorder = new SolidColorBrush(Color.FromArgb(255, 68, 74, 82));
            var whiteFg = new SolidColorBrush(Colors.White);
            var amberFg = new SolidColorBrush(Color.FromArgb(255, 255, 176, 0));

            RouteModeCarBtn.Background = _travelMode == "Drive" ? activeBg : idleBg;
            RouteModeCarBtn.BorderBrush = _travelMode == "Drive" ? activeBorder : idleBorder;
            RouteModeCarBtn.BorderThickness = new Thickness(_travelMode == "Drive" ? 2 : 1);
            RouteModeCarBtn.Foreground = _travelMode == "Drive" ? amberFg : whiteFg;

            RouteModeMotoBtn.Background = _travelMode == "Motorcycle" ? activeBg : idleBg;
            RouteModeMotoBtn.BorderBrush = _travelMode == "Motorcycle" ? activeBorder : idleBorder;
            RouteModeMotoBtn.BorderThickness = new Thickness(_travelMode == "Motorcycle" ? 2 : 1);
            RouteModeMotoBtn.Foreground = _travelMode == "Motorcycle" ? amberFg : whiteFg;

            RouteModeWalkBtn.Background = _travelMode == "Walk" ? activeBg : idleBg;
            RouteModeWalkBtn.BorderBrush = _travelMode == "Walk" ? activeBorder : idleBorder;
            RouteModeWalkBtn.BorderThickness = new Thickness(_travelMode == "Walk" ? 2 : 1);
            RouteModeWalkBtn.Foreground = _travelMode == "Walk" ? amberFg : whiteFg;
        }

        private async void RouteMode_Click(object sender, RoutedEventArgs e)
        {
            var btn = sender as Button;
            if (btn == null) return;
            _travelMode = btn.Tag as string ?? "Drive";
            UpdateRouteModeButtons();
            if (_selectedPlace != null)
            {
                RouteMetaText.Text = "Recalculating route...";
                _currentRoute = await _net.CalculateRouteAsync(RouteOriginLat(), RouteOriginLon(), _selectedPlace.Lat, _selectedPlace.Lon, _travelMode, GetTomTomKey());
                if (_currentRoute != null)
                {
                    SyncMapStateToJs();
                    RouteMetaText.Text = FormatDurationClean(_currentRoute.TotalDurationSeconds) + " · " + FormatDistanceClean(_currentRoute.TotalDistanceMeters) + " · " + _currentRoute.SourceLabel;
                }
                else
                {
                    RouteMetaText.Text = "Couldn't recalculate route right now.";
                }
            }
        }

        private string FormatDurationClean(double seconds)
        {
            int mins = Math.Max(1, (int)Math.Round(seconds / 60.0));
            if (mins < 60) return mins + " min";
            int hrs = mins / 60;
            int rem = mins % 60;
            return hrs + " hr " + rem + " min";
        }

        private void UpdateTurnArrows(string modifier, string instruction)
        {
            string m = ((modifier ?? "") + " " + (instruction ?? "")).ToLowerInvariant();
            bool isLeft = m.Contains("left");
            bool isRight = m.Contains("right");
            NavTurnArrowText.Text = isLeft ? "↰" : (isRight ? "↱" : "↑");
            var bright = new SolidColorBrush(Colors.White);
            var dim = new SolidColorBrush(Color.FromArgb(255, 90, 96, 104));
            LaneLeftIcon.Foreground = isLeft ? bright : dim;
            LaneRightIcon.Foreground = isRight ? bright : dim;
            LaneStraightIcon.Foreground = (!isLeft && !isRight) ? bright : dim;
        }

        public void EndNavigationFromNotification() { EndActiveNav_Click(this, new RoutedEventArgs()); }

        private void EndActiveNav_Click(object sender, RoutedEventArgs e)
        {
            if (_navigating && _selectedPlace != null && _navStartedAtMs > 0)
            {
                long endMs = TimelineService.NowUnixMs();
                if (endMs - _navStartedAtMs >= 120000L)
                {
                    int durMin = Math.Max(1, (int)((endMs - _navStartedAtMs) / 60000L));
                    _timeline.RecordTrip(_selectedPlace.Name, _selectedPlace.Subtitle, _selectedPlace.Lat, _selectedPlace.Lon, _navStartDistKm, durMin, _travelMode, _navStartedAtMs, endMs, durMin / 2);
                }
                _navStartedAtMs = 0;
            }
            _navigating = false;
            _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, false);
            UpdateDisplayRequestState();
            if (DirectionsFabBtn != null) DirectionsFabBtn.Visibility = Visibility.Visible;
            if (OledToggleBtn != null) OledToggleBtn.Visibility = Visibility.Collapsed;
            if (HudToggleBtn != null) HudToggleBtn.Visibility = Visibility.Collapsed;
            if (QuickMuteBtn != null) QuickMuteBtn.Visibility = Visibility.Collapsed;
            StartNavBtn.Content = "Start navigation";
            ActiveNavBottomBar.Visibility = Visibility.Collapsed;
            HomeSpeedBadge.Visibility = Visibility.Collapsed;
            NavTopBanner.Visibility = Visibility.Collapsed;
            if (LandscapeNavCard != null) LandscapeNavCard.Visibility = Visibility.Collapsed;
            if (LandscapeLeftHandle != null) LandscapeLeftHandle.Visibility = Visibility.Collapsed;
            if (LandscapeRightHandle != null) LandscapeRightHandle.Visibility = Visibility.Collapsed;
            BottomNavBar.Visibility = Visibility.Visible;
            SearchBarPanel.Visibility = Visibility.Visible;
            RouteCard.Visibility = Visibility.Collapsed;
            _currentRoute = null;
            _selectedPlace = null;
            _customStartPlace = null;
            StartLocationLabel.Text = "From: Your location";
            StartLocationPanel.Visibility = Visibility.Collapsed;
            ResetOledIdleText();
            ApplyOrientationChrome();
            PushLiveTileUpdate();
            SyncMapStateToJs();
        }

        private async void StartStopNav_Click(object sender, RoutedEventArgs e)
        {
            if (!_navigating && _currentRoute != null)
            {
                DismissSearchDropdown();
                _navigating = true;
                _navStartedAtMs = TimelineService.NowUnixMs();
                _navStartDistKm = _currentRoute.TotalDistanceMeters / 1000.0;
                _lastGpsFixUnixMs = TimelineService.NowUnixMs();
                if (_tunnelCoastTimer == null)
                {
                    _tunnelCoastTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
                    _tunnelCoastTimer.Tick += (ts, te) =>
                    {
                        if (!_navigating || _currentRoute == null || _currentRoute.Points == null || _currentRoute.Points.Count < 2) return;
                        long silence = TimelineService.NowUnixMs() - _lastGpsFixUnixMs;
                        double spdKmh = _lastSpeedMps * 3.6;
                        if (silence >= 2500L && silence <= 8000L && spdKmh >= 22.0)
                        {
                            double rad = _lastHeadingDeg * Math.PI / 180.0;
                            double dLat = (_lastSpeedMps * Math.Cos(rad)) / 111320.0;
                            double dLon = (_lastSpeedMps * Math.Sin(rad)) / (111320.0 * Math.Max(0.1, Math.Cos(_curLat * Math.PI / 180.0)));
                            var snapped = SnapToRoutePolyline(_curLat + dLat, _curLon + dLon, _currentRoute.Points, 60.0);
                            _curLat = snapped.Latitude;
                            _curLon = snapped.Longitude;
                            SyncMapStateToJs();
                        }
                    };
                }
                _tunnelCoastTimer.Start();
                _stepIndex = 0;
                if (DirectionsFabBtn != null) DirectionsFabBtn.Visibility = Visibility.Collapsed;
                if (OledToggleBtn != null) OledToggleBtn.Visibility = Visibility.Visible;
            if (HudToggleBtn != null) HudToggleBtn.Visibility = Visibility.Visible;
                if (QuickMuteBtn != null) QuickMuteBtn.Visibility = Visibility.Collapsed; // Speaker icon lives cleanly in ActiveNavBottomBar
                UpdateDisplayRequestState();
                DrivingDynamicsService.StartTripTelemetry(_currentRoute.TotalDurationSeconds, _altitudeMeters.HasValue ? (double?)_altitudeMeters.Value : null);
                _announced500 = false;
                _announced100 = false;
                StartNavBtn.Content = "End navigation";

                // Hide RouteCard, BottomNavBar, SearchBarPanel -> show exact Android Active Navigation UI!
                RouteCard.Visibility = Visibility.Collapsed;
                BottomNavBar.Visibility = Visibility.Collapsed;
                SearchBarPanel.Visibility = Visibility.Collapsed;
                MapStatusPill.Visibility = Visibility.Collapsed;
                NavTopBanner.Visibility = Visibility.Visible;
                ActiveNavBottomBar.Visibility = Visibility.Visible;
                _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, true);
                _gpu.AnimatePanelEntrance(NavTopBanner, -24f);
                _gpu.AnimatePanelEntrance(ActiveNavBottomBar, 24f);
            HomeSpeedBadge.Visibility = _oledActive ? Visibility.Collapsed : Visibility.Visible;

                var firstStep = _currentRoute.Steps.Count > 0 ? _currentRoute.Steps[0] : null;
                string firstInstr = firstStep != null && !string.IsNullOrWhiteSpace(firstStep.Instruction)
                    ? firstStep.Instruction
                    : "Head out on your route";
                double firstDist = (firstStep != null && firstStep.DistanceMeters > 10)
                    ? firstStep.DistanceMeters
                    : _currentRoute.TotalDistanceMeters;
                string etaStr = FormatDurationClean(_currentRoute.TotalDurationSeconds);
                string totDistStr = FormatDistanceClean(_currentRoute.TotalDistanceMeters);
                string arrTime = FormatArrivalClock(_currentRoute.TotalDurationSeconds);
                string spdStr = HomeSpeedValue.Text + " " + HomeSpeedUnit.Text;

                NavDistanceText.Text = FormatDistanceClean(firstDist);
                NavInstructionText.Text = firstInstr;
                UpdateTurnArrows(firstStep != null ? firstStep.Modifier : "straight", firstInstr);
                ActiveNavEtaText.Text = etaStr;
                ActiveNavSubText.Text = totDistStr + " · " + arrTime + " · " + spdStr;
                if (LandscapeNavArrowText != null) LandscapeNavArrowText.Text = NavTurnArrowText.Text;
                if (LandscapeNavTopText != null) LandscapeNavTopText.Text = FormatDistanceClean(firstDist) + " · " + firstInstr;
                if (LandscapeNavSpeedText != null) LandscapeNavSpeedText.Text = spdStr;
                if (LandscapeNavDistText != null) LandscapeNavDistText.Text = totDistStr;
                if (LandscapeNavEtaText != null) LandscapeNavEtaText.Text = arrTime;
                SyncHudDisplay();
                ApplyOrientationChrome();

                OledDistText.Text = FormatDistanceClean(firstDist);
                OledStreetText.Text = firstInstr;
                OledEtaText.Text = etaStr;
                OledSubText.Text = totDistStr + " · " + arrTime;

                _viewLat = RouteOriginLat();
                _viewLon = RouteOriginLon();
                _zoom = Math.Max(_zoom, 15);
                SyncMapStateToJs();
                PushLiveTileUpdate();
                LiveTileService.UpdateActionCenterNavNotification(_selectedPlace != null ? _selectedPlace.Name : "Navigation", FormatDistanceClean(firstDist) + " · " + firstInstr, etaStr, totDistStr, silentUpdate: false);
                await _audio.SpeakAsync(LocalizationService.T("all_set") + " " + firstInstr, "mb_route_ready.wav");
            }
            else
            {
                EndActiveNav_Click(sender, e);
            }
        }


        private void UpdateHomeWorkButtons()
        {
            try
            {
                var local = ApplicationData.Current.LocalSettings.Values;
                string hName = local.ContainsKey("home_name") ? (local["home_name"] as string) : null;
                string wName = local.ContainsKey("work_name") ? (local["work_name"] as string) : null;
                if (HomeShortcutSubText != null) HomeShortcutSubText.Text = !string.IsNullOrEmpty(hName) ? hName.ToLowerInvariant() : "hold to set here";
                if (WorkShortcutSubText != null) WorkShortcutSubText.Text = !string.IsNullOrEmpty(wName) ? wName.ToLowerInvariant() : "hold to set here";
            }
            catch { }
        }

        private void SaveHomeCoordinates(string name, double lat, double lon)
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            local["home_name"] = string.IsNullOrEmpty(name) ? "Home" : name;
            local["home_lat"] = lat;
            local["home_lon"] = lon;
            UpdateHomeWorkButtons();
        }

        private void SaveWorkCoordinates(string name, double lat, double lon)
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            local["work_name"] = string.IsNullOrEmpty(name) ? "Work" : name;
            local["work_lat"] = lat;
            local["work_lon"] = lon;
            UpdateHomeWorkButtons();
        }

        private void SetHomeFromSelected_Click(object sender, RoutedEventArgs e)
        {
            if (_selectedPlace == null) return;
            SaveHomeCoordinates(_selectedPlace.Name, _selectedPlace.Lat, _selectedPlace.Lon);
            RouteMetaText.Text = "Saved as Home";
        }

        private void SetWorkFromSelected_Click(object sender, RoutedEventArgs e)
        {
            if (_selectedPlace == null) return;
            SaveWorkCoordinates(_selectedPlace.Name, _selectedPlace.Lat, _selectedPlace.Lon);
            RouteMetaText.Text = "Saved as Work";
        }

        private async void RouteToHomeOrWork(string prefix, string fallbackLabel)
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            if (!local.ContainsKey(prefix + "_lat") || !local.ContainsKey(prefix + "_lon"))
            {
                SavedStatusText.Text = "Press and hold " + fallbackLabel + " to save your current location.";
                return;
            }
            double lat = Convert.ToDouble(local[prefix + "_lat"]);
            double lon = Convert.ToDouble(local[prefix + "_lon"]);
            string name = (local[prefix + "_name"] as string) ?? fallbackLabel;
            var item = new PlaceItem { Name = name, Lat = lat, Lon = lon };
            TabMap_Click(this, new RoutedEventArgs());
            _selectedPlace = item;
            _viewLat = item.Lat;
            _viewLon = item.Lon;
            _zoom = 14;
            SyncMapStateToJs();
            RouteCard.Visibility = Visibility.Visible;
            RouteTitleText.Text = item.Name;
            RouteMetaText.Text = "Working out the best way there";
            _currentRoute = await _net.CalculateRouteAsync(RouteOriginLat(), RouteOriginLon(), item.Lat, item.Lon, _travelMode, GetTomTomKey());
            if (_currentRoute != null)
            {
                SyncMapStateToJs();
                RouteMetaText.Text = FormatDurationClean(_currentRoute.TotalDurationSeconds) + " · " + FormatDistanceClean(_currentRoute.TotalDistanceMeters) + " · " + _currentRoute.SourceLabel;
            }
            else RouteMetaText.Text = "Couldn't find a route right now. Check your connection.";
        }

        private void HomeShortcut_Click(object sender, RoutedEventArgs e) { RouteToHomeOrWork("home", "Home"); }
        private void WorkShortcut_Click(object sender, RoutedEventArgs e) { RouteToHomeOrWork("work", "Work"); }

        private void HomeShortcut_Holding(object sender, Windows.UI.Xaml.Input.HoldingRoutedEventArgs e)
        {
            if (e.HoldingState == Windows.UI.Input.HoldingState.Started)
            {
                SaveHomeCoordinates("Home", _curLat, _curLon);
                SavedStatusText.Text = "Home saved to your current location.";
            }
        }

        private void HomeShortcut_RightTapped(object sender, Windows.UI.Xaml.Input.RightTappedRoutedEventArgs e)
        {
            SaveHomeCoordinates("Home", _curLat, _curLon);
            SavedStatusText.Text = "Home saved to your current location.";
        }

        private void WorkShortcut_Holding(object sender, Windows.UI.Xaml.Input.HoldingRoutedEventArgs e)
        {
            if (e.HoldingState == Windows.UI.Input.HoldingState.Started)
            {
                SaveWorkCoordinates("Work", _curLat, _curLon);
                SavedStatusText.Text = "Work saved to your current location.";
            }
        }

        private void WorkShortcut_RightTapped(object sender, Windows.UI.Xaml.Input.RightTappedRoutedEventArgs e)
        {
            SaveWorkCoordinates("Work", _curLat, _curLon);
            SavedStatusText.Text = "Work saved to your current location.";
        }

        private void DeleteSavedPlace_Click(object sender, RoutedEventArgs e)
        {
            var btn = sender as Button;
            string name = btn != null ? (btn.Tag as string) : null;
            if (string.IsNullOrEmpty(name)) return;
            _savedPlaces.RemoveAll(p => string.Equals(p.Name, name, StringComparison.Ordinal));
            SavedListView.ItemsSource = null;
            SavedListView.ItemsSource = _savedPlaces;
            SavedStatusText.Text = _savedPlaces.Count == 0 ? "Tap Save on any place to keep it here." : (_savedPlaces.Count + " saved place(s)");
        }

        private void SaveCurrentPlace_Click(object sender, RoutedEventArgs e)
        {
            if (_selectedPlace == null) return;
            if (!_savedPlaces.Any(p => p.Name == _selectedPlace.Name)) _savedPlaces.Add(_selectedPlace);
            _audio.PlayChime("mb_pack_done.wav");
            ShowMapStatus("Saved " + _selectedPlace.Name);
        }

        private DateTime _lastTilePushUtc = DateTime.MinValue;

        private void PushLiveTileUpdate()
        {
            try
            {
                var saved = _tiles.GetDownloadedDistricts();
                string offSummary = saved.Count == 0
                    ? ""
                    : string.Join(", ", saved.Take(3).Select(d => d.DisplayName));
                string modeLbl = _oledActive ? "OLED" : (_isDark ? "Dark Mono" : "Light Mono");
                string dest = _selectedPlace != null ? _selectedPlace.Name : "MonoBeam";
                string turn = _navigating ? OledStreetText.Text : "";
                string eta = _navigating ? OledEtaText.Text : "";
                string dist = (_navigating && _currentRoute != null) ? FormatDistanceClean(_currentRoute.TotalDistanceMeters) : "";
                string spd = HomeSpeedValue.Text + " " + HomeSpeedUnit.Text;
                LiveTileService.UpdateLiveTile(_navigating, dest, turn, eta, dist, modeLbl, saved.Count, offSummary, spd);
                if (_navigating)
                {
                    string turnBanner = string.IsNullOrWhiteSpace(NavDistanceText.Text) ? turn : (NavDistanceText.Text + " · " + turn);
                    LiveTileService.UpdateActionCenterNavNotification(dest, turnBanner, eta, dist, silentUpdate: true);
                }
                else
                {
                    LiveTileService.ClearActionCenterNavNotification();
                }
            }
            catch { }
        }

        private void ResetOledIdleText()
        {
            OledDistText.Text = "Lights down";
            OledStreetText.Text = "We'll keep guiding you.";
            OledEtaText.Text = OledSpeedValue.Text + " " + OledSpeedUnit.Text;
            OledSubText.Text = "OLED Power Saving";
        }

        private async void ClearRoute_Click(object sender, RoutedEventArgs e)
        {
            _navigating = false;
            _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, false);
            _currentRoute = null;
            _selectedPlace = null;
            _customStartPlace = null;
            StartLocationLabel.Text = "From: Your location";
            StartLocationPanel.Visibility = Visibility.Collapsed;
            RouteCard.Visibility = Visibility.Collapsed;
            ActiveNavBottomBar.Visibility = Visibility.Collapsed;
            NavTopBanner.Visibility = Visibility.Collapsed;
            SearchBarPanel.Visibility = Visibility.Visible;
            ResetOledIdleText();
            PushLiveTileUpdate();
            SyncMapStateToJs();
        }

        private async void EnterOled_Click(object sender, RoutedEventArgs e)
        {
            _oledActive = true;
            _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, false);
            _gpu.StopGpsHaloPulse(NativeGpsHalo);
            if (NativeGpsHalo != null) NativeGpsHalo.Visibility = Visibility.Collapsed;
            OledOverlay.Visibility = Visibility.Visible;
            _gpu.AnimatePanelEntrance(OledOverlay, 0f);
            _rightFanExpanded = false;
            _rightFanExpanded = false;
            BottomNavBar.Visibility = Visibility.Collapsed;
            RightRailPanel.Visibility = Visibility.Collapsed;
            if (LandscapeRightFanPanel != null) LandscapeRightFanPanel.Visibility = Visibility.Collapsed;
            if (DirectionsFabBtn != null) DirectionsFabBtn.Visibility = Visibility.Collapsed;
            if (AltitudeBadge != null) AltitudeBadge.Visibility = Visibility.Collapsed;
            if (LandscapeLeftHandle != null) LandscapeLeftHandle.Visibility = Visibility.Collapsed;
            if (LandscapeRightHandle != null) LandscapeRightHandle.Visibility = Visibility.Collapsed;
            if (LandscapeLeftDrawer != null) LandscapeLeftDrawer.Visibility = Visibility.Collapsed;
            if (LandscapeNavCard != null) LandscapeNavCard.Visibility = Visibility.Collapsed;
            if (DirectionsFabBtn != null) DirectionsFabBtn.Visibility = Visibility.Collapsed;
            if (AltitudeBadge != null) AltitudeBadge.Visibility = Visibility.Collapsed;
            HomeSpeedBadge.Visibility = Visibility.Collapsed;
            MapStatusPill.Visibility = Visibility.Collapsed;
            SearchBarPanel.Visibility = Visibility.Collapsed;
            RouteCard.Visibility = Visibility.Collapsed;
            ActiveNavBottomBar.Visibility = Visibility.Collapsed;
            NavTopBanner.Visibility = Visibility.Collapsed;
            _audio.PlayChime("mb_oled_toggle.wav");
            UpdateDisplayRequestState();
            if (_geolocator != null) try { _geolocator.MovementThreshold = 12; } catch { }
            ApplyThemeAndLoadMap();
            if (_navigating && _currentRoute != null && _selectedPlace != null) UpdateLiveGuidance(_curLat, _curLon);
            else ResetOledIdleText();
            PushLiveTileUpdate();
        }

        private int _oledDimLevel = 0;

        private void CycleOledDim_Click(object sender, RoutedEventArgs e)
        {
            _oledDimLevel = (_oledDimLevel + 1) % 3;
            OledDimScrim.Opacity = _oledDimLevel == 0 ? 0.0 : (_oledDimLevel == 1 ? 0.35 : 0.62);
            if (OledDimText != null) OledDimText.Text = _oledDimLevel == 0 ? "A" : (_oledDimLevel == 1 ? "L" : "D");
        }

        private void ExitOled_Tapped(object sender, Windows.UI.Xaml.Input.TappedRoutedEventArgs e) { ExitOled_Click(sender, new RoutedEventArgs()); }

        private async void ExitOled_Click(object sender, RoutedEventArgs e)
        {
            _oledActive = false;
            OledOverlay.Visibility = Visibility.Collapsed;
            RightRailPanel.Visibility = Visibility.Visible;
            HomeSpeedBadge.Visibility = Visibility.Visible;
            if (_navigating)
            {
                BottomNavBar.Visibility = Visibility.Collapsed;
                RouteCard.Visibility = Visibility.Collapsed;
                NavTopBanner.Visibility = Visibility.Visible;
                ActiveNavBottomBar.Visibility = Visibility.Visible;
                _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, true);
                _gpu.AnimatePanelEntrance(NavTopBanner, -24f);
                _gpu.AnimatePanelEntrance(ActiveNavBottomBar, 24f);
            }
            else
            {
                BottomNavBar.Visibility = Visibility.Visible;
                SearchBarPanel.Visibility = Visibility.Visible;
                ActiveNavBottomBar.Visibility = Visibility.Collapsed;
                if (_currentRoute != null) RouteCard.Visibility = Visibility.Visible;
            }
            if (_displayRequest != null) { _displayRequest.RequestRelease(); _displayRequest = null; }
            if (_geolocator != null) try { _geolocator.MovementThreshold = 8; } catch { }
            ApplyThemeAndLoadMap();
            ApplyOrientationChrome();
        }

        private void EnterHud_Click(object sender, RoutedEventArgs e)
        {
            _hudActive = true;
            _oledActive = false;
            OledOverlay.Visibility = Visibility.Collapsed;
            _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, false);
            _gpu.StopGpsHaloPulse(NativeGpsHalo);
            if (NativeGpsHalo != null) NativeGpsHalo.Visibility = Visibility.Collapsed;
            if (HudOverlay != null)
            {
                HudOverlay.Visibility = Visibility.Visible;
                _gpu.AnimatePanelEntrance(HudOverlay, 0f);
            }
            BottomNavBar.Visibility = Visibility.Collapsed;
            RightRailPanel.Visibility = Visibility.Collapsed;
            if (LandscapeRightFanPanel != null) LandscapeRightFanPanel.Visibility = Visibility.Collapsed;
            if (LandscapeLeftHandle != null) LandscapeLeftHandle.Visibility = Visibility.Collapsed;
            if (LandscapeRightHandle != null) LandscapeRightHandle.Visibility = Visibility.Collapsed;
            if (LandscapeLeftDrawer != null) LandscapeLeftDrawer.Visibility = Visibility.Collapsed;
            if (LandscapeNavCard != null) LandscapeNavCard.Visibility = Visibility.Collapsed;
            HomeSpeedBadge.Visibility = Visibility.Collapsed;
            MapStatusPill.Visibility = Visibility.Collapsed;
            SearchBarPanel.Visibility = Visibility.Collapsed;
            RouteCard.Visibility = Visibility.Collapsed;
            ActiveNavBottomBar.Visibility = Visibility.Collapsed;
            NavTopBanner.Visibility = Visibility.Collapsed;
            _audio.PlayChime("mb_oled_toggle.wav");
            SyncHudDisplay();
            UpdateDisplayRequestState();
        }

        private void ExitHud_Click(object sender, RoutedEventArgs e)
        {
            _hudActive = false;
            if (HudOverlay != null) HudOverlay.Visibility = Visibility.Collapsed;
            StopOledBurnInTimer();
            UpdateDisplayRequestState();
            if (_navigating && !_ecoModeEnabled)
            {
                _gpu.SetNavigationPitch(MapPerspectiveContainer, MapPerspectiveHost, true);
            }
            ApplyOrientationChrome();
        }

        private void ToggleHudMirror_Click(object sender, RoutedEventArgs e)
        {
            _hudMirrored = !_hudMirrored;
            if (HudMirrorTransform != null) HudMirrorTransform.ScaleY = _hudMirrored ? -1.0 : 1.0;
            if (HudMirrorBtnText != null) HudMirrorBtnText.Text = _hudMirrored ? "WINDSHIELD MIRROR" : "UPRIGHT VIEW";
        }

        private void CycleHudDim_Click(object sender, RoutedEventArgs e)
        {
            _hudDimLevel = (_hudDimLevel + 1) % 4;
            double[] ops = new double[] { 0.0, 0.32, 0.58, 0.78 };
            string[] lbls = new string[] { "B", "M", "D", "U" };
            if (HudDimScrim != null) HudDimScrim.Opacity = ops[_hudDimLevel];
            if (HudDimText != null) HudDimText.Text = lbls[_hudDimLevel];
        }

        private static double ComputeBearingDeg(double lat1, double lon1, double lat2, double lon2)
        {
            double phi1 = lat1 * Math.PI / 180.0;
            double phi2 = lat2 * Math.PI / 180.0;
            double dLon = (lon2 - lon1) * Math.PI / 180.0;
            double y = Math.Sin(dLon) * Math.Cos(phi2);
            double x = Math.Cos(phi1) * Math.Sin(phi2) - Math.Sin(phi1) * Math.Cos(phi2) * Math.Cos(dLon);
            double brng = Math.Atan2(y, x) * 180.0 / Math.PI;
            return (brng + 360.0) % 360.0;
        }

        private static double DistanceToPolylineMeters(double lat, double lon, List<BasicGeoposition> pts)
        {
            if (pts == null || pts.Count == 0) return 0.0;
            if (pts.Count == 1) return HaversineMeters(lat, lon, pts[0].Latitude, pts[0].Longitude);
            double best = double.MaxValue;
            double cosLat = Math.Cos(lat * Math.PI / 180.0);
            for (int i = 0; i < pts.Count - 1; i++)
            {
                double ax = (pts[i].Longitude - lon) * 111320.0 * cosLat;
                double ay = (pts[i].Latitude - lat) * 111320.0;
                double bx = (pts[i + 1].Longitude - lon) * 111320.0 * cosLat;
                double by = (pts[i + 1].Latitude - lat) * 111320.0;
                double dx = bx - ax, dy = by - ay;
                double lenSq = dx * dx + dy * dy;
                double t = lenSq > 1e-6 ? Math.Max(0.0, Math.Min(1.0, -(ax * dx + ay * dy) / lenSq)) : 0.0;
                double px = ax + t * dx, py = ay + t * dy;
                double d = Math.Sqrt(px * px + py * py);
                if (d < best) best = d;
            }
            return best;
        }

        private void RenderHudVectorMap(double lat, double lon, double headingDeg)
        {
            if (HudVectorMapCanvas == null || !_hudActive) return;
            long nowMs = TimelineService.NowUnixMs();
            long minInterval = _ecoModeEnabled ? 250L : 80L;
            if (nowMs - _lastHudMapDrawMs < minInterval) return;
            _lastHudMapDrawMs = nowMs;

            HudVectorMapCanvas.Children.Clear();
            double W = 210.0, H = 186.0;
            double cx = W * 0.5, cy = H * 0.78;
            // Dynamic speed lookahead: 400m city -> 1500m highway
            double speedKmh = _lastSpeedMps * 3.6;
            double lookaheadM = Math.Max(400.0, Math.Min(1500.0, 400.0 + speedKmh * 10.0));
            double pxPerM = (H * 0.70) / lookaheadM;
            double rad = -headingDeg * Math.PI / 180.0;
            double cosR = Math.Cos(rad), sinR = Math.Sin(rad);
            double cosLat = Math.Cos(lat * Math.PI / 180.0);

            Func<double, double, Windows.Foundation.Point> project = (plat, plon) =>
            {
                double eastM = (plon - lon) * 111320.0 * cosLat;
                double northM = (plat - lat) * 111320.0;
                // Rotate into heading-up frame
                double rx = eastM * cosR - northM * sinR;
                double ry = eastM * sinR + northM * cosR;
                return new Windows.Foundation.Point(cx + rx * pxPerM, cy - ry * pxPerM);
            };

            if (_currentRoute != null && _currentRoute.Points != null && _currentRoute.Points.Count > 1)
            {
                // Draw upcoming route polyline with thick 5.5px anti-ghosting white stroke
                var routePts = _currentRoute.Points;
                int startIdx = 0;
                double bestD = double.MaxValue;
                for (int i = 0; i < routePts.Count; i++)
                {
                    double d = HaversineMeters(lat, lon, routePts[i].Latitude, routePts[i].Longitude);
                    if (d < bestD) { bestD = d; startIdx = i; }
                }

                // Secondary route tail (slightly dimmer gray for depth past next turn)
                var fullLine = new Windows.UI.Xaml.Shapes.Polyline
                {
                    Stroke = new SolidColorBrush(Color.FromArgb(145, 255, 255, 255)),
                    StrokeThickness = 4.0,
                    StrokeLineJoin = Windows.UI.Xaml.Media.PenLineJoin.Round,
                    StrokeStartLineCap = Windows.UI.Xaml.Media.PenLineCap.Round,
                    StrokeEndLineCap = Windows.UI.Xaml.Media.PenLineCap.Round
                };
                // Primary bold immediate corridor (next ~lookaheadM)
                var nearLine = new Windows.UI.Xaml.Shapes.Polyline
                {
                    Stroke = new SolidColorBrush(Colors.White),
                    StrokeThickness = 6.0,
                    StrokeLineJoin = Windows.UI.Xaml.Media.PenLineJoin.Round,
                    StrokeStartLineCap = Windows.UI.Xaml.Media.PenLineCap.Round,
                    StrokeEndLineCap = Windows.UI.Xaml.Media.PenLineCap.Round
                };

                double accumM = 0.0;
                double prevLat = lat, prevLon = lon;
                int maxIdx = Math.Min(routePts.Count - 1, startIdx + 120);
                var originPt = project(lat, lon);
                nearLine.Points.Add(originPt);
                fullLine.Points.Add(originPt);

                for (int i = startIdx; i <= maxIdx; i++)
                {
                    var gp = routePts[i];
                    accumM += HaversineMeters(prevLat, prevLon, gp.Latitude, gp.Longitude);
                    prevLat = gp.Latitude;
                    prevLon = gp.Longitude;
                    var sp = project(gp.Latitude, gp.Longitude);
                    if (sp.X < -60 || sp.X > W + 60 || sp.Y < -60 || sp.Y > H + 60)
                    {
                        if (accumM > lookaheadM * 1.15) break;
                    }
                    fullLine.Points.Add(sp);
                    if (accumM <= lookaheadM * 0.72) nearLine.Points.Add(sp);
                    if (accumM > lookaheadM * 1.4) break;
                }
                if (fullLine.Points.Count > 1) HudVectorMapCanvas.Children.Add(fullLine);
                if (nearLine.Points.Count > 1) HudVectorMapCanvas.Children.Add(nearLine);

                // Highlight next maneuver junction node
                if (_currentRoute.Steps != null && _stepIndex >= 0 && _stepIndex < _currentRoute.Steps.Count)
                {
                    var step = _currentRoute.Steps[_stepIndex];
                    var jp = project(step.Lat, step.Lon);
                    if (jp.X >= 4 && jp.X <= W - 4 && jp.Y >= 4 && jp.Y <= H - 4)
                    {
                        var node = new Windows.UI.Xaml.Shapes.Ellipse
                        {
                            Width = 14, Height = 14,
                            Fill = new SolidColorBrush(Color.FromArgb(255, 255, 176, 0)),
                            Stroke = new SolidColorBrush(Colors.Black),
                            StrokeThickness = 2
                        };
                        Canvas.SetLeft(node, jp.X - 7);
                        Canvas.SetTop(node, jp.Y - 7);
                        HudVectorMapCanvas.Children.Add(node);
                    }
                }
            }
            else
            {
                // Idle fallback forward horizon guide line
                var idleLine = new Windows.UI.Xaml.Shapes.Line
                {
                    X1 = cx, Y1 = cy, X2 = cx, Y2 = 24,
                    Stroke = new SolidColorBrush(Color.FromArgb(140, 255, 255, 255)),
                    StrokeThickness = 5.0,
                    StrokeDashArray = new DoubleCollection { 3, 2 }
                };
                HudVectorMapCanvas.Children.Add(idleLine);
            }

            // Crisp bottom-center vehicle chevron
            var chevron = new Windows.UI.Xaml.Shapes.Polygon
            {
                Fill = new SolidColorBrush(Colors.White),
                Stroke = new SolidColorBrush(Colors.Black),
                StrokeThickness = 2
            };
            chevron.Points.Add(new Windows.Foundation.Point(cx, cy - 13));
            chevron.Points.Add(new Windows.Foundation.Point(cx + 10, cy + 9));
            chevron.Points.Add(new Windows.Foundation.Point(cx, cy + 3));
            chevron.Points.Add(new Windows.Foundation.Point(cx - 10, cy + 9));
            HudVectorMapCanvas.Children.Add(chevron);
        }

        private void SyncHudDisplay()
        {
            if (HudTurnArrowText != null && NavTurnArrowText != null) HudTurnArrowText.Text = NavTurnArrowText.Text;
            if (HudDistText != null && NavDistanceText != null) HudDistText.Text = NavDistanceText.Text;
            if (HudStreetText != null && NavInstructionText != null) HudStreetText.Text = NavInstructionText.Text;
            if (HudLaneLeft != null && LaneLeftIcon != null) HudLaneLeft.Foreground = LaneLeftIcon.Foreground;
            if (HudLaneStraight != null && LaneStraightIcon != null) HudLaneStraight.Foreground = LaneStraightIcon.Foreground;
            if (HudLaneRight != null && LaneRightIcon != null) HudLaneRight.Foreground = LaneRightIcon.Foreground;
            if (HudSpeedLimitText != null)
            {
                int dispLim = _useMiles ? (int)Math.Round(_speedLimitKmh * 0.621371) : _speedLimitKmh;
                HudSpeedLimitText.Text = dispLim.ToString();
            }
            if (HudSpeedUnit != null) HudSpeedUnit.Text = _useMiles ? "mph" : "km/h";
            if (HudEtaText != null && LandscapeNavEtaText != null && LandscapeNavDistText != null)
            {
                HudEtaText.Text = LandscapeNavEtaText.Text + " · " + LandscapeNavDistText.Text;
            }
            if (HudBatteryWarnText != null)
            {
                try
                {
                    int pct = Windows.System.Power.PowerManager.RemainingChargePercent;
                    if (pct <= 20)
                    {
                        HudBatteryWarnText.Text = "BAT " + pct + "%";
                        HudBatteryWarnText.Visibility = Visibility.Visible;
                    }
                    else HudBatteryWarnText.Visibility = Visibility.Collapsed;
                }
                catch { HudBatteryWarnText.Visibility = Visibility.Collapsed; }
            }
            ApplyHudOrientation();
            RenderHudVectorMap(_curLat, _curLon, _lastHeadingDeg);
        }

        private void ApplyHudOrientation()
        {
            if (HudLeftZone == null || HudCenterZone == null || HudRightZone == null) return;
            if (_isLandscapeMode)
            {
                // 3-column horizontal automotive HUD (fits 640px wide comfortably)
                Grid.SetRow(HudLeftZone, 0); Grid.SetColumn(HudLeftZone, 0); Grid.SetColumnSpan(HudLeftZone, 1);
                Grid.SetRow(HudCenterZone, 0); Grid.SetColumn(HudCenterZone, 1); Grid.SetColumnSpan(HudCenterZone, 1);
                Grid.SetRow(HudRightZone, 0); Grid.SetColumn(HudRightZone, 2); Grid.SetColumnSpan(HudRightZone, 1);
                HudLeftZone.Margin = new Thickness(0, 0, 14, 0);
                HudCenterZone.Margin = new Thickness(0);
                HudRightZone.Margin = new Thickness(14, 0, 0, 0);
                HudRightZone.HorizontalAlignment = HorizontalAlignment.Left;
            }
            else
            {
                // Stacked vertical Portrait HUD (zero horizontal overflow on 360px phones!)
                Grid.SetRow(HudLeftZone, 0); Grid.SetColumn(HudLeftZone, 0); Grid.SetColumnSpan(HudLeftZone, 1);
                Grid.SetRow(HudRightZone, 0); Grid.SetColumn(HudRightZone, 2); Grid.SetColumnSpan(HudRightZone, 1);
                Grid.SetRow(HudCenterZone, 1); Grid.SetColumn(HudCenterZone, 0); Grid.SetColumnSpan(HudCenterZone, 3);
                HudLeftZone.Margin = new Thickness(0, 0, 8, 8);
                HudCenterZone.Margin = new Thickness(0, 4, 0, 4);
                HudRightZone.Margin = new Thickness(8, 0, 0, 8);
                HudRightZone.HorizontalAlignment = HorizontalAlignment.Right;
            }
        }


        private async Task LoadRouteOptionsAndRenderAsync(double tLat, double tLon)
        {
            var opts = await _net.CalculateRouteOptionsAsync(RouteOriginLat(), RouteOriginLon(), tLat, tLon, _travelMode, GetTomTomKey(), _waypoints);
            _routeOptions = opts ?? new List<NavRouteResult>();
            _selectedRouteOptionIndex = 0;
            _currentRoute = _routeOptions.Count > 0 ? _routeOptions[0] : null;
            RenderRouteOptionPills();
            UpdateWaypointsUi();
            if (_currentRoute != null)
            {
                string tag = string.IsNullOrEmpty(_currentRoute.RouteTag) ? "" : (_currentRoute.RouteTag + " · ");
                RouteMetaText.Text = tag + FormatDurationClean(_currentRoute.TotalDurationSeconds) + " · " + FormatDistanceClean(_currentRoute.TotalDistanceMeters) + " · " + _currentRoute.SourceLabel;
                SyncMapStateToJs();
            }
        }

        private void RenderRouteOptionPills()
        {
            if (RouteOptionsPanel == null) return;
            RouteOptionsPanel.Children.Clear();
            if (_routeOptions == null || _routeOptions.Count == 0)
            {
                RouteOptionsPanel.Visibility = Visibility.Collapsed;
                return;
            }
            RouteOptionsPanel.Visibility = Visibility.Visible;
            for (int i = 0; i < _routeOptions.Count; i++)
            {
                int idx = i;
                var opt = _routeOptions[i];
                bool sel = (idx == _selectedRouteOptionIndex);
                string tag = string.IsNullOrEmpty(opt.RouteTag) ? "Route" : opt.RouteTag;
                string label = tag + " · " + FormatDurationClean(opt.TotalDurationSeconds);
                if (!string.IsNullOrEmpty(opt.BadgeNote)) label += "\n" + opt.BadgeNote;
                var pillText = new TextBlock
                {
                    Text = label,
                    Foreground = new SolidColorBrush(sel ? Windows.UI.Colors.Black : Windows.UI.Colors.White),
                    FontSize = 11,
                    FontWeight = sel ? Windows.UI.Text.FontWeights.SemiBold : Windows.UI.Text.FontWeights.Normal
                };
                var btn = new Button
                {
                    Content = pillText,
                    Background = new SolidColorBrush(sel ? Windows.UI.Colors.White : Windows.UI.Color.FromArgb(220, 32, 36, 42)),
                    Foreground = new SolidColorBrush(sel ? Windows.UI.Colors.Black : Windows.UI.Colors.White),
                    BorderThickness = new Thickness(0),
                    Padding = new Thickness(10, 5, 10, 5),
                    Margin = new Thickness(0, 0, 6, 0)
                };
                btn.Click += (s, ev) =>
                {
                    _selectedRouteOptionIndex = idx;
                    _currentRoute = _routeOptions[idx];
                    RenderRouteOptionPills();
                    RouteMetaText.Text = (string.IsNullOrEmpty(_currentRoute.RouteTag) ? "" : (_currentRoute.RouteTag + " · ")) +
                        FormatDurationClean(_currentRoute.TotalDurationSeconds) + " · " + FormatDistanceClean(_currentRoute.TotalDistanceMeters) + " · " + _currentRoute.SourceLabel;
                    SyncMapStateToJs();
                };
                RouteOptionsPanel.Children.Add(btn);
            }
        }

        private void UpdateWaypointsUi()
        {
            if (WaypointsStatusPanel == null || WaypointsStatusText == null) return;
            if (_waypoints.Count == 0)
            {
                WaypointsStatusPanel.Visibility = Visibility.Collapsed;
            }
            else
            {
                WaypointsStatusPanel.Visibility = Visibility.Visible;
                WaypointsStatusText.Text = "Stops: " + string.Join(" -> ", _waypoints.Select(w => w.Name));
            }
        }

        private async void ClearWaypoints_Click(object sender, RoutedEventArgs e)
        {
            _waypoints.Clear();
            UpdateWaypointsUi();
            if (_selectedPlace != null) await LoadRouteOptionsAndRenderAsync(_selectedPlace.Lat, _selectedPlace.Lon);
        }

        private async void AlongRouteCat_Click(object sender, RoutedEventArgs e)
        {
            var btn = sender as Button;
            string cat = btn != null && btn.Tag != null ? btn.Tag.ToString() : "fuel";
            if (_currentRoute == null || _currentRoute.Points == null || _currentRoute.Points.Count < 2 || AlongRouteStopsPanel == null) return;
            AlongRouteStopsPanel.Children.Clear();
            AlongRouteStopsPanel.Visibility = Visibility.Visible;
            AlongRouteStopsPanel.Children.Add(new TextBlock { Text = "Finding along route...", Foreground = new SolidColorBrush(Windows.UI.Color.FromArgb(180, 255, 255, 255)), FontSize = 11 });
            var stops = await _net.SearchAlongRouteAsync(cat, _currentRoute.Points, GetTomTomKey());
            AlongRouteStopsPanel.Children.Clear();
            if (stops.Count == 0)
            {
                AlongRouteStopsPanel.Visibility = Visibility.Collapsed;
                return;
            }
            foreach (var st in stops.Take(3))
            {
                var captured = st;
                var stopBtn = new Button
                {
                    Content = "+ " + captured.Name + " · " + captured.Subtitle,
                    Background = new SolidColorBrush(Windows.UI.Color.FromArgb(200, 24, 28, 34)),
                    Foreground = new SolidColorBrush(Windows.UI.Colors.White),
                    BorderThickness = new Thickness(0),
                    FontSize = 11,
                    HorizontalAlignment = HorizontalAlignment.Stretch,
                    HorizontalContentAlignment = HorizontalAlignment.Left,
                    Margin = new Thickness(0, 2, 0, 2),
                    Padding = new Thickness(8, 4, 8, 4)
                };
                stopBtn.Click += async (s2, e2) =>
                {
                    AlongRouteStopsPanel.Visibility = Visibility.Collapsed;
                    if (_waypoints.Count < 3) _waypoints.Add(captured);
                    UpdateWaypointsUi();
                    if (_selectedPlace != null) await LoadRouteOptionsAndRenderAsync(_selectedPlace.Lat, _selectedPlace.Lon);
                };
                AlongRouteStopsPanel.Children.Add(stopBtn);
            }
        }

        private BasicGeoposition SnapToRoutePolyline(double lat, double lon, List<BasicGeoposition> pts, double maxSnapMeters)
        {
            double bestLat = lat, bestLon = lon, bestDist = double.PositiveInfinity;
            double cosLat = Math.Max(0.1, Math.Cos(lat * Math.PI / 180.0));
            for (int i = 0; i < pts.Count - 1; i++)
            {
                double ax = pts[i].Longitude * cosLat, ay = pts[i].Latitude;
                double bx = pts[i + 1].Longitude * cosLat, by = pts[i + 1].Latitude;
                double px = lon * cosLat, py = lat;
                double dx = bx - ax, dy = by - ay;
                double len2 = dx * dx + dy * dy;
                double t = len2 > 1e-12 ? Math.Max(0.0, Math.Min(1.0, ((px - ax) * dx + (py - ay) * dy) / len2)) : 0.0;
                double pLat = ay + t * dy;
                double pLon = (ax + t * dx) / cosLat;
                double d = HaversineMeters(lat, lon, pLat, pLon);
                if (d < bestDist) { bestDist = d; bestLat = pLat; bestLon = pLon; }
            }
            if (bestDist <= maxSnapMeters) return new BasicGeoposition { Latitude = bestLat, Longitude = bestLon };
            return new BasicGeoposition { Latitude = lat, Longitude = lon };
        }

        private async void UpdateLiveGuidance(double lat, double lon)
        {
            if (_currentRoute == null || _selectedPlace == null) return;
            _lastGpsFixUnixMs = TimelineService.NowUnixMs();
            if (_currentRoute.Points != null && _currentRoute.Points.Count >= 2)
            {
                var snapped = SnapToRoutePolyline(lat, lon, _currentRoute.Points, 35.0);
                lat = snapped.Latitude;
                lon = snapped.Longitude;
                _curLat = lat;
                _curLon = lon;
            }
            long nowSnap = TimelineService.NowUnixMs();
            if (nowSnap - _lastSnapToRoadMs >= 45000L && (_lastSnapLat == 0.0 || HaversineMeters(_lastSnapLat, _lastSnapLon, lat, lon) >= 250.0))
            {
                _lastSnapToRoadMs = nowSnap;
                _lastSnapLat = lat;
                _lastSnapLon = lon;
                string ttSnapKey = GetTomTomKey();
                if (!string.IsNullOrWhiteSpace(ttSnapKey))
                {
                    int posted = await _net.FetchPostedSpeedLimitKmhAsync(lat, lon, ttSnapKey);
                    if (posted >= 20 && SpeedLimitSlider != null)
                        SpeedLimitSlider.Value = Math.Max(40, Math.Min(120, posted));
                }
            }
            double distDest = HaversineMeters(lat, lon, _selectedPlace.Lat, _selectedPlace.Lon);
            if (distDest < 40.0)
            {
                _navigating = false;
                if (_hudActive) { _hudActive = false; if (HudOverlay != null) HudOverlay.Visibility = Visibility.Collapsed; }
                UpdateDisplayRequestState();
                if (_navStartedAtMs > 0)
                {
                    long arrEndMs = TimelineService.NowUnixMs();
                    double arrDurSec = (arrEndMs - _navStartedAtMs) / 1000.0;
                    int arrDurMin = Math.Max(1, (int)Math.Round(arrDurSec / 60.0));
                    _timeline.RecordTrip(_selectedPlace.Name, _selectedPlace.Subtitle, _selectedPlace.Lat, _selectedPlace.Lon, _navStartDistKm, arrDurMin, _travelMode, _navStartedAtMs, arrEndMs, arrDurMin / 2);
                    DrivingDynamicsService.FinishTripTelemetry(arrDurSec);
                    RefreshDrivingDynamicsUi();
                    var _pubTask = PublishDrivingDynamicsAsync();
                }
                OledDistText.Text = "Arrived";
                OledStreetText.Text = "You're here.";
                NavInstructionText.Text = "You're here.";
                StartNavBtn.Content = "Start navigation";
                await _audio.SpeakAsync(LocalizationService.T("arrived"), "mb_arrive.wav");
                return;
            }
            // P0: Off-route detection with hysteresis (3 consecutive fixes > 60m, 15s cooldown)
            if (_currentRoute.Points != null && _currentRoute.Points.Count > 1)
            {
                double offRouteM = DistanceToPolylineMeters(lat, lon, _currentRoute.Points);
                if (offRouteM > 60.0)
                {
                    _offRouteHits++;
                    long nowRr = TimelineService.NowUnixMs();
                    if (_offRouteHits >= 3 && (nowRr - _lastRerouteMs) >= 15000L)
                    {
                        _offRouteHits = 0;
                        _lastRerouteMs = nowRr;
                        _announced500 = false;
                        _announced100 = false;
                        _stepIndex = 0;
                        _currentStepInitialDistM = 1.0;
                        await _audio.SpeakAsync("Rerouting", "mb_reroute.wav");
                        await RecalculateActiveRouteAsync();
                        return;
                    }
                }
                else
                {
                    _offRouteHits = 0;
                }
            }

            // P0: Live _stepIndex advancement using real GPS distance to each maneuver
            var steps = _currentRoute.Steps;
            string instr = "Continue on route";
            string curMod = "straight";
            double distTurn = distDest;
            string thenInstr = "";
            string thenMod = "straight";
            if (steps != null && steps.Count > 0)
            {
                if (_stepIndex >= steps.Count) _stepIndex = steps.Count - 1;
                while (_stepIndex < steps.Count - 1)
                {
                    double dStep = HaversineMeters(lat, lon, steps[_stepIndex].Lat, steps[_stepIndex].Lon);
                    double dNext = HaversineMeters(lat, lon, steps[_stepIndex + 1].Lat, steps[_stepIndex + 1].Lon);
                    if (dStep <= 35.0 || (dNext + 25.0 < dStep && dStep < 120.0))
                    {
                        _stepIndex++;
                        _announced500 = false;
                        _announced100 = false;
                        _currentStepInitialDistM = Math.Max(50.0, steps[_stepIndex].DistanceMeters > 10 ? steps[_stepIndex].DistanceMeters : dNext);
                    }
                    else break;
                }
                var cur = steps[_stepIndex];
                instr = string.IsNullOrWhiteSpace(cur.Instruction) ? "Continue" : cur.Instruction;
                curMod = string.IsNullOrWhiteSpace(cur.Modifier) ? "straight" : cur.Modifier;
                double liveStepM = HaversineMeters(lat, lon, cur.Lat, cur.Lon);
                distTurn = Math.Min(distDest, liveStepM > 1.0 ? liveStepM : (cur.DistanceMeters > 10 ? cur.DistanceMeters : distDest));
                if (_currentStepInitialDistM < distTurn) _currentStepInitialDistM = Math.Max(50.0, distTurn);

                if (_stepIndex + 1 < steps.Count)
                {
                    var nxt = steps[_stepIndex + 1];
                    thenInstr = string.IsNullOrWhiteSpace(nxt.Road) ? (nxt.Instruction ?? "") : nxt.Road;
                    thenMod = string.IsNullOrWhiteSpace(nxt.Modifier) ? "straight" : nxt.Modifier;
                }
            }

            // Update OLED + HUD "Then" next-maneuver preview pills & turn countdown bar
            string thenGlyph = thenMod.Contains("left") ? "↰" : (thenMod.Contains("right") ? "↱" : "↑");
            if (OledThenPill != null && OledThenText != null && OledThenArrowText != null)
            {
                if (!string.IsNullOrWhiteSpace(thenInstr))
                {
                    OledThenPill.Visibility = Visibility.Visible;
                    OledThenArrowText.Text = thenGlyph;
                    OledThenText.Text = thenInstr;
                }
                else OledThenPill.Visibility = Visibility.Collapsed;
            }
            if (HudThenPill != null && HudThenText != null && HudThenArrowText != null)
            {
                if (!string.IsNullOrWhiteSpace(thenInstr))
                {
                    HudThenPill.Visibility = Visibility.Visible;
                    HudThenArrowText.Text = thenGlyph;
                    HudThenText.Text = thenInstr;
                }
                else HudThenPill.Visibility = Visibility.Collapsed;
            }
            if (HudTurnProgressFill != null)
            {
                double frac = _currentStepInitialDistM > 1.0 ? Math.Max(0.05, Math.Min(1.0, distTurn / _currentStepInitialDistM)) : 1.0;
                HudTurnProgressFill.Width = 190.0 * frac;
            }
            double avgMps = _currentRoute.TotalDurationSeconds > 1.0
                ? Math.Max(2.0, Math.Min(32.0, _currentRoute.TotalDistanceMeters / _currentRoute.TotalDurationSeconds))
                : 10.0;
            double remSecLive = DrivingDynamicsService.RecordLiveSampleAndComputeRemainingSeconds(
                distDest,
                avgMps,
                _lastSpeedMps,
                _altitudeMeters.HasValue ? (double?)_altitudeMeters.Value : null,
                _travelMode);
            int remMins = Math.Max(1, (int)Math.Round(remSecLive / 60.0));
            string distLabel = FormatDistanceClean(distTurn);
            string remDistLabel = FormatDistanceClean(distDest);

            string etaFormatted = FormatDurationClean(remMins * 60.0);
            string arrClock = FormatArrivalClock(remMins * 60.0);
            string curSpd = HomeSpeedValue.Text + " " + HomeSpeedUnit.Text;
            OledDistText.Text = distLabel;
            OledStreetText.Text = instr;
            NavDistanceText.Text = distLabel;
            NavInstructionText.Text = instr;
            if (NavThenText != null)
            {
                if (!string.IsNullOrWhiteSpace(thenInstr))
                {
                    NavThenText.Text = "Then " + thenGlyph + " " + thenInstr;
                    NavThenText.Visibility = Visibility.Visible;
                }
                else NavThenText.Visibility = Visibility.Collapsed;
            }
            if (NavLanesText != null)
            {
                string curLanes = (steps != null && _stepIndex >= 0 && _stepIndex < steps.Count) ? (steps[_stepIndex].Lanes ?? "") : "";
                if (!string.IsNullOrWhiteSpace(curLanes))
                {
                    NavLanesText.Text = curLanes;
                    NavLanesText.Visibility = Visibility.Visible;
                    if (LegacyLaneIconsBox != null) LegacyLaneIconsBox.Visibility = Visibility.Collapsed;
                }
                else
                {
                    NavLanesText.Visibility = Visibility.Collapsed;
                    if (LegacyLaneIconsBox != null) LegacyLaneIconsBox.Visibility = Visibility.Visible;
                }
            }
            // Throttled Speed-Adaptive Auto-Zoom (paused automatically in OLED Power-Saving Mode)
            if (!_oledActive)
            {
                long nowZ = TimelineService.NowUnixMs();
                double spdKmh = _lastSpeedMps * 3.6;
                bool nearTurn = distTurn <= 220.0;
                if (nearTurn || (nowZ - _lastZoomAdaptMs >= 4500L && Math.Abs(spdKmh - _lastZoomAdaptKmh) >= 12.0))
                {
                    int targetZoom = nearTurn ? 17 : (spdKmh >= 75.0 ? 15 : (spdKmh >= 45.0 ? 16 : 16));
                    if (_zoom != targetZoom)
                    {
                        _zoom = targetZoom;
                        SyncMapStateToJs();
                    }
                    _lastZoomAdaptMs = nowZ;
                    _lastZoomAdaptKmh = spdKmh;
                }
            }
            UpdateTurnArrows(steps != null && steps.Count > 0 ? steps[_stepIndex].Modifier : "straight", instr);
            ActiveNavEtaText.Text = etaFormatted;
            ActiveNavSubText.Text = remDistLabel + " · " + arrClock + " · " + curSpd;
            if (LandscapeNavArrowText != null) LandscapeNavArrowText.Text = NavTurnArrowText.Text;
            if (LandscapeNavTopText != null) LandscapeNavTopText.Text = distLabel + " · " + NavInstructionText.Text;
            if (LandscapeNavSpeedText != null) LandscapeNavSpeedText.Text = curSpd;
            if (LandscapeNavDistText != null) LandscapeNavDistText.Text = remDistLabel;
            if (LandscapeNavEtaText != null) LandscapeNavEtaText.Text = arrClock;
            SyncHudDisplay();
            OledEtaText.Text = etaFormatted;
            OledSubText.Text = remDistLabel + " · " + arrClock;
            if ((DateTime.UtcNow - _lastTilePushUtc).TotalSeconds >= 15)
            {
                _lastTilePushUtc = DateTime.UtcNow;
                PushLiveTileUpdate();
            }

            double earlyWarnM, actionWarnM;
            DrivingDynamicsService.ComputeTurnWarnDistancesMeters(_lastSpeedMps, _travelMode, out earlyWarnM, out actionWarnM);
            if (!_announced500 && distTurn <= earlyWarnM && distTurn > actionWarnM * 1.35)
            {
                _announced500 = true;
                int spokenDist = Math.Max(100, (int)(Math.Round(distTurn / 50.0) * 50.0));
                await _audio.SpeakAsync(LocalizationService.FormatInMeters(spokenDist, instr), "mb_turn_prompt.wav");
            }
            else if (!_announced100 && distTurn <= actionWarnM)
            {
                _announced100 = true;
                int spokenDist = Math.Max(40, (int)(Math.Round(distTurn / 10.0) * 10.0));
                await _audio.SpeakAsync(LocalizationService.FormatInMeters(spokenDist, instr), "mb_turn_prompt.wav");
            }
        }

        private static double HaversineMeters(double lat1, double lon1, double lat2, double lon2)
        {
            const double R = 6371000.0;
            double dLat = (lat2 - lat1) * Math.PI / 180.0;
            double dLon = (lon2 - lon1) * Math.PI / 180.0;
            double a = Math.Sin(dLat / 2) * Math.Sin(dLat / 2) +
                Math.Cos(lat1 * Math.PI / 180.0) * Math.Cos(lat2 * Math.PI / 180.0) *
                Math.Sin(dLon / 2) * Math.Sin(dLon / 2);
            return 2.0 * R * Math.Atan2(Math.Sqrt(a), Math.Sqrt(1.0 - a));
        }

        private void UpdateBottomTabHighlight(int activeIndex)
        {
            var activeBg = new SolidColorBrush(Color.FromArgb(255, 26, 29, 36));
            var clearBg = new SolidColorBrush(Colors.Transparent);
            var whiteFg = new SolidColorBrush(Colors.White);
            var dimFg = new SolidColorBrush(Color.FromArgb(255, 122, 128, 138));
            Border[] pills = new Border[] { TabMapPill, TabOfflinePill, TabSavedPill, TabSettingsPill };
            TextBlock[] icons = new TextBlock[] { TabMapIcon, TabOfflineIcon, TabSavedIcon, TabSettingsIcon };
            TextBlock[] labels = new TextBlock[] { TabMapLabel, TabOfflineLabel, TabSavedLabel, TabSettingsLabel };
            for (int i = 0; i < 4; i++)
            {
                bool on = (i == activeIndex);
                if (pills[i] != null) pills[i].Background = on ? activeBg : clearBg;
                if (icons[i] != null) icons[i].Foreground = on ? whiteFg : dimFg;
                if (labels[i] != null)
                {
                    labels[i].Foreground = on ? whiteFg : dimFg;
                    labels[i].FontWeight = on ? Windows.UI.Text.FontWeights.SemiBold : Windows.UI.Text.FontWeights.Light;
                }
            }
        }

        private void TabMap_Click(object sender, RoutedEventArgs e)
        {
            if (TimelineOverlay != null) TimelineOverlay.Visibility = Visibility.Collapsed;
            if (DirectionsPlannerOverlay != null) DirectionsPlannerOverlay.Visibility = Visibility.Collapsed;
            MapTab.Visibility = Visibility.Visible; OfflineTab.Visibility = Visibility.Collapsed; SavedTab.Visibility = Visibility.Collapsed; SettingsTab.Visibility = Visibility.Collapsed;
            UpdateBottomTabHighlight(0);
        
            ApplyOrientationChrome();
        }

        private async void TabOffline_Click(object sender, RoutedEventArgs e)
        {
            await UpdateOfflineFreeSpaceAsync();
            if (TimelineOverlay != null) TimelineOverlay.Visibility = Visibility.Collapsed;
            if (DirectionsPlannerOverlay != null) DirectionsPlannerOverlay.Visibility = Visibility.Collapsed;
            MapTab.Visibility = Visibility.Collapsed; OfflineTab.Visibility = Visibility.Visible; SavedTab.Visibility = Visibility.Collapsed; SettingsTab.Visibility = Visibility.Collapsed;
            UpdateBottomTabHighlight(1);
            ShowOfflineLevel(0);
        
            ApplyOrientationChrome();
        }

        private void TabSaved_Click(object sender, RoutedEventArgs e)
        {
            if (TimelineOverlay != null) TimelineOverlay.Visibility = Visibility.Collapsed;
            if (DirectionsPlannerOverlay != null) DirectionsPlannerOverlay.Visibility = Visibility.Collapsed;
            UpdateHomeWorkButtons();
            MapTab.Visibility = Visibility.Collapsed; OfflineTab.Visibility = Visibility.Collapsed; SavedTab.Visibility = Visibility.Visible; SettingsTab.Visibility = Visibility.Collapsed;
            UpdateBottomTabHighlight(2);
            SavedListView.ItemsSource = null;
            SavedListView.ItemsSource = _savedPlaces;
            SavedStatusText.Text = _savedPlaces.Count == 0 ? "Tap Save on any place to keep it here." : (_savedPlaces.Count + " saved place(s)");
        
            ApplyOrientationChrome();
        }

        private async void SavedListView_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            var item = SavedListView.SelectedItem as PlaceItem;
            if (item == null) return;
            SavedListView.SelectedItem = null;
            TabMap_Click(this, new RoutedEventArgs());
            _selectedPlace = item;
            _viewLat = item.Lat;
            _viewLon = item.Lon;
            _zoom = 14;
            SyncMapStateToJs();
            RouteCard.Visibility = Visibility.Visible;
            RouteTitleText.Text = item.Name;
            RouteMetaText.Text = "Working out the best way there";
            _waypoints.Clear();
            await LoadRouteOptionsAndRenderAsync(item.Lat, item.Lon);
        }


        private void TabSwipe_ManipulationCompleted(object sender, ManipulationCompletedRoutedEventArgs e)
        {
            double dx = e.Cumulative.Translation.X;
            double dy = e.Cumulative.Translation.Y;
            if (Math.Abs(dx) < 55 || Math.Abs(dx) < Math.Abs(dy) * 1.2) return;
            int cur = 0;
            if (OfflineTab.Visibility == Visibility.Visible) cur = 1;
            else if (SavedTab.Visibility == Visibility.Visible) cur = 2;
            else if (SettingsTab.Visibility == Visibility.Visible) cur = 3;
            int next = dx < 0 ? (cur + 1) % 4 : (cur + 3) % 4;
            if (next == 0) TabMap_Click(this, new RoutedEventArgs());
            else if (next == 1) TabOffline_Click(this, new RoutedEventArgs());
            else if (next == 2) TabSaved_Click(this, new RoutedEventArgs());
            else TabSettings_Click(this, new RoutedEventArgs());
        }

        private void TabSettings_Click(object sender, RoutedEventArgs e)
        {
            if (TimelineOverlay != null) TimelineOverlay.Visibility = Visibility.Collapsed;
            if (DirectionsPlannerOverlay != null) DirectionsPlannerOverlay.Visibility = Visibility.Collapsed;
            MapTab.Visibility = Visibility.Collapsed; OfflineTab.Visibility = Visibility.Collapsed; SavedTab.Visibility = Visibility.Collapsed; SettingsTab.Visibility = Visibility.Visible;
            UpdateBottomTabHighlight(3);
        
            ApplyOrientationChrome();
        }

        private async Task UpdateOfflineFreeSpaceAsync()
        {
            if (OfflineFreeSpaceText == null) return;
            try
            {
                var basicProps = await ApplicationData.Current.LocalFolder.GetBasicPropertiesAsync();
                var props = await basicProps.RetrievePropertiesAsync(new string[] { "System.FreeSpace" });
                if (props != null && props.ContainsKey("System.FreeSpace") && props["System.FreeSpace"] != null)
                {
                    ulong freeBytes = Convert.ToUInt64(props["System.FreeSpace"]);
                    double freeGb = freeBytes / (1024.0 * 1024.0 * 1024.0);
                    OfflineFreeSpaceText.Text = string.Format(CultureInfo.InvariantCulture, "{0:0.00} GB free on phone", freeGb);
                }
            }
            catch { }
        }

        private void OfflineSearchBox_TextChanged(object sender, TextChangedEventArgs e)
        {
            string q = (OfflineSearchBox != null ? OfflineSearchBox.Text : "").Trim().ToLowerInvariant();
            if (string.IsNullOrEmpty(q))
            {
                ShowOfflineLevel(_offlineLevel);
                return;
            }
            var hits = _districtCatalog.Where(r =>
                (r.DisplayName ?? "").ToLowerInvariant().Contains(q) ||
                (r.Country ?? "").ToLowerInvariant().Contains(q) ||
                (r.State ?? "").ToLowerInvariant().Contains(q)).Take(40).ToList();
            var rows = new List<OfflineRegionItem>();
            foreach (var r in hits)
            {
                bool dl = _tiles.IsDistrictDownloaded(r.Slug);
                rows.Add(new OfflineRegionItem
                {
                    Slug = r.Slug,
                    DisplayName = r.DisplayName + " (" + r.Country + ")",
                    IsFolder = false,
                    IsDownloaded = dl,
                    FolderSubtitle = dl ? "Ready offline" : "Tap to download"
                });
            }
            OfflineListView.ItemsSource = rows;
            OfflineStatusText.Text = rows.Count + " matching region(s)";
        }

        private void OfflineBrowseWorld_Click(object sender, RoutedEventArgs e) { ShowOfflineLevel(1); }
        private void OfflineBack_Click(object sender, RoutedEventArgs e) { if (_offlineLevel > 0) ShowOfflineLevel(_offlineLevel - 1); }

        private async void SaveCurrentAreaOffline_Click(object sender, RoutedEventArgs e)
        {
            var custom = OfflineTileEngine.CreateCustomAreaRegion(_viewLat, _viewLon);
            await DownloadDistrictRegionAsync(custom);
        }

        private void CancelDownload_Click(object sender, RoutedEventArgs e)
        {
            if (_downloadCts != null) _downloadCts.Cancel();
        }

        private void ShowOfflineLevel(int lvl)
        {
            _offlineLevel = lvl;
            OfflineBackBtn.Visibility = lvl == 0 ? Visibility.Collapsed : Visibility.Visible;
            var rows = new List<OfflineRegionItem>();

            if (lvl == 0)
            {
                OfflineHeaderText.Text = "offline";
                var saved = _tiles.GetDownloadedDistricts();
                if (saved.Count == 0)
                {
                    OfflineStatusText.Text = "Nothing downloaded yet. Tap Download maps to pick a district, or Save map area for anywhere on Earth.";
                }
                else
                {
                    double totMb = saved.Sum(d => d.TotalBytes) / (1024.0 * 1024.0);
                    OfflineStatusText.Text = string.Format("{0} district(s) ready offline · {1:0.1} MB on phone", saved.Count, totMb);
                    foreach (var d in saved)
                    {
                        rows.Add(new OfflineRegionItem
                        {
                            Slug = d.Slug,
                            DisplayName = d.DisplayName,
                            IsFolder = false,
                            IsDownloaded = true,
                            SizeBytes = d.TotalBytes,
                            FolderSubtitle = string.Format("{0:0.1} MB · {1} tiles · Ready offline", d.TotalBytes / (1024.0 * 1024.0), d.TileCount)
                        });
                    }
                }
            }
            else if (lvl == 1)
            {
                OfflineHeaderText.Text = "world";
                OfflineStatusText.Text = "Choose a continent";
                foreach (var cont in _districtCatalog.Select(r => r.Continent).Distinct())
                {
                    int cnt = _districtCatalog.Where(r => r.Continent == cont).Select(r => r.Country).Distinct().Count();
                    rows.Add(new OfflineRegionItem { Slug = cont, DisplayName = cont, IsFolder = true, FolderSubtitle = cnt + " country(ies) ›" });
                }
            }
            else if (lvl == 2)
            {
                OfflineHeaderText.Text = (_selectedContinent ?? "").ToLowerInvariant();
                OfflineStatusText.Text = "Choose a country";
                foreach (var ctry in _districtCatalog.Where(r => r.Continent == _selectedContinent).Select(r => r.Country).Distinct())
                {
                    int cnt = _districtCatalog.Where(r => r.Country == ctry).Select(r => r.State).Distinct().Count();
                    rows.Add(new OfflineRegionItem { Slug = ctry, DisplayName = ctry, IsFolder = true, FolderSubtitle = cnt + " state(s) / province(s) ›" });
                }
            }
            else if (lvl == 3)
            {
                OfflineHeaderText.Text = (_selectedCountry ?? "").ToLowerInvariant();
                OfflineStatusText.Text = "Choose a state or province";
                foreach (var st in _districtCatalog.Where(r => r.Country == _selectedCountry).Select(r => r.State).Distinct())
                {
                    int cnt = _districtCatalog.Count(r => r.Country == _selectedCountry && r.State == st);
                    rows.Add(new OfflineRegionItem { Slug = st, DisplayName = st, IsFolder = true, FolderSubtitle = cnt + " district(s) / subdivision(s) ›" });
                }
            }
            else if (lvl == 4)
            {
                OfflineHeaderText.Text = (_selectedState ?? "").ToLowerInvariant();
                OfflineStatusText.Text = "Download the entire state at once, or pick individual districts below";
                var stateDistricts = _districtCatalog.Where(r => r.Country == _selectedCountry && r.State == _selectedState).ToList();
                if (stateDistricts.Count > 1)
                {
                    var remaining = stateDistricts.Where(r => !_tiles.IsDistrictDownloaded(r.Slug)).ToList();
                    bool allSaved = remaining.Count == 0;
                    int remTiles = remaining.Sum(r => OfflineTileEngine.EstimateTileCount(r));
                    double remMb = remTiles * 0.018;
                    rows.Add(new OfflineRegionItem
                    {
                        Slug = "__ENTIRE_STATE__",
                        DisplayName = "Download entire " + _selectedState,
                        IsFolder = false,
                        IsDownloaded = allSaved,
                        SizeBytes = (long)(remMb * 1024 * 1024),
                        FolderSubtitle = allSaved
                            ? string.Format("All {0} districts downloaded · Ready offline", stateDistricts.Count)
                            : string.Format("{0} of {1} districts left · ~{2:0.0} MB · Tap to download all", remaining.Count, stateDistricts.Count, remMb)
                    });
                }
                foreach (var reg in stateDistricts)
                {
                    bool saved = _tiles.IsDistrictDownloaded(reg.Slug);
                    int estTiles = OfflineTileEngine.EstimateTileCount(reg);
                    double estMb = estTiles * 0.018;
                    rows.Add(new OfflineRegionItem
                    {
                        Slug = reg.Slug,
                        DisplayName = reg.DisplayName,
                        IsFolder = false,
                        IsDownloaded = saved,
                        SizeBytes = (long)(estMb * 1024 * 1024),
                        FolderSubtitle = saved ? "Downloaded · Ready offline" : string.Format("~{0:0.0} MB ({1} tiles) · Tap to download", estMb, estTiles)
                    });
                }
            }

            OfflineListView.ItemsSource = rows;
        }

        private async void OfflineListView_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            var sel = OfflineListView.SelectedItem as OfflineRegionItem;
            if (sel == null) return;
            OfflineListView.SelectedItem = null;

            if (sel.IsFolder)
            {
                if (_offlineLevel == 1) { _selectedContinent = sel.DisplayName; ShowOfflineLevel(2); }
                else if (_offlineLevel == 2) { _selectedCountry = sel.DisplayName; ShowOfflineLevel(3); }
                else if (_offlineLevel == 3) { _selectedState = sel.DisplayName; ShowOfflineLevel(4); }
                return;
            }

            if (!sel.IsDownloaded)
            {
                if (sel.Slug == "__ENTIRE_STATE__")
                {
                    await DownloadEntireStateAsync(_selectedCountry, _selectedState);
                    return;
                }
                var reg = _districtCatalog.FirstOrDefault(r => r.Slug == sel.Slug);
                if (reg != null) await DownloadDistrictRegionAsync(reg);
            }
        }


        private async Task DownloadEntireStateAsync(string country, string state)
        {
            if (_downloadCts != null) return;
            var pending = _districtCatalog
                .Where(r => r.Country == country && r.State == state && !_tiles.IsDistrictDownloaded(r.Slug))
                .ToList();
            if (pending.Count == 0)
            {
                OfflineStatusText.Text = "All districts in " + state + " are already offline.";
                return;
            }

            _downloadCts = new CancellationTokenSource();
            DownloadProgressPanel.Visibility = Visibility.Visible;
            DownloadProgressBar.Value = 0;
            int completedCount = 0;
            bool cancelled = false;

            for (int idx = 0; idx < pending.Count; idx++)
            {
                if (_downloadCts == null || _downloadCts.IsCancellationRequested) { cancelled = true; break; }
                var region = pending[idx];
                int currentIdx = idx + 1;
                DownloadProgressText.Text = string.Format("{0} ({1}/{2}): {3}...", state, currentIdx, pending.Count, region.DisplayName);

                bool ok = await _tiles.DownloadDistrictAsync(
                    region,
                    _isDark,
                    async (done, total, bytes) =>
                    {
                        await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () =>
                        {
                            double subPct = total > 0 ? (done * 100.0 / total) : 0;
                            double overallPct = ((idx * 100.0) + subPct) / pending.Count;
                            double mb = bytes / (1024.0 * 1024.0);
                            DownloadProgressBar.Value = overallPct;
                            DownloadProgressText.Text = string.Format("{0} ({1}/{2}) · {3}: {4}/{5} ({6:0.1} MB)", state, currentIdx, pending.Count, region.DisplayName, done, total, mb);
                        });
                    },
                    _downloadCts.Token);

                if (ok) completedCount++;
                else if (_downloadCts == null || _downloadCts.IsCancellationRequested) { cancelled = true; break; }
            }

            if (_downloadCts != null) { _downloadCts.Dispose(); _downloadCts = null; }
            DownloadProgressPanel.Visibility = Visibility.Collapsed;

            if (!cancelled && completedCount == pending.Count)
            {
                _audio.PlayChime("mb_pack_done.wav");
                OfflineStatusText.Text = "Entire " + state + " (" + completedCount + " districts) is ready offline!";
            }
            else
            {
                OfflineStatusText.Text = string.Format("Downloaded {0}/{1} districts in {2}. Tap again to resume the rest.", completedCount, pending.Count, state);
            }
            ShowOfflineLevel(_offlineLevel);
            PushLiveTileUpdate();
        }

        private async Task DownloadDistrictRegionAsync(DistrictRegion region)
        {
            if (_downloadCts != null) return;
            _downloadCts = new CancellationTokenSource();
            DownloadProgressPanel.Visibility = Visibility.Visible;
            DownloadProgressBar.Value = 0;
            DownloadProgressText.Text = "Downloading " + region.DisplayName + "...";

            bool ok = await _tiles.DownloadDistrictAsync(
                region,
                _isDark,
                async (done, total, bytes) =>
                {
                    await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () =>
                    {
                        double pct = total > 0 ? (done * 100.0 / total) : 0;
                        double mb = bytes / (1024.0 * 1024.0);
                        DownloadProgressBar.Value = pct;
                        DownloadProgressText.Text = string.Format("{0}: {1}/{2} tiles ({3:0.1} MB)", region.DisplayName, done, total, mb);
                    });
                },
                _downloadCts.Token);

            _downloadCts.Dispose();
            _downloadCts = null;
            DownloadProgressPanel.Visibility = Visibility.Collapsed;

            if (ok)
            {
                _audio.PlayChime("mb_pack_done.wav");
                OfflineStatusText.Text = region.DisplayName + " is ready offline!";
                _viewLat = (region.MinLat + region.MaxLat) / 2.0;
                _viewLon = (region.MinLon + region.MaxLon) / 2.0;
                _zoom = 13;
                SyncMapStateToJs();
            }
            else
            {
                OfflineStatusText.Text = "Download paused or cancelled. Check Wi-Fi and try again.";
            }
            ShowOfflineLevel(_offlineLevel);
            PushLiveTileUpdate();
        }

        private void DeleteOfflinePack_Click(object sender, RoutedEventArgs e)
        {
            var btn = sender as Button;
            string slug = btn != null ? (btn.Tag as string) : null;
            if (string.IsNullOrWhiteSpace(slug)) return;
            _tiles.DeleteDistrict(slug);
            OfflineStatusText.Text = "Removed offline district from this phone.";
            ShowOfflineLevel(_offlineLevel);
            PushLiveTileUpdate();
            SyncMapStateToJs();
        }

        private void SaveTomTomKey_Click(object sender, RoutedEventArgs e)
        {
            ApplicationData.Current.LocalSettings.Values["TomTomKey"] = (TomTomKeyBox.Text ?? "").Trim();
            ApplyThemeAndLoadMap();
            _audio.PlayChime("mb_pack_done.wav");
        }

        private void TrafficToggle_Toggled(object sender, RoutedEventArgs e)
        {
            ApplicationData.Current.LocalSettings.Values["LiveTraffic"] = TrafficToggle.IsOn;
            ApplyThemeAndLoadMap();
        }

        private async void PreviewVoice_Click(object sender, RoutedEventArgs e)
        {
            await _audio.SpeakAsync("All set. MonoBeam is ready.", "mb_route_ready.wav");
        }
    
        private bool _isLandscapeMode = false;
        private bool _rightFanExpanded = false;

        private void MainPage_SizeChanged(object sender, SizeChangedEventArgs e)
        {
            _isLandscapeMode = e.NewSize.Width > e.NewSize.Height;
            ApplyOrientationChrome();
        }

        private void ApplyOrientationChrome()
        {
            bool onMap = MapTab.Visibility == Visibility.Visible && !_oledActive && !_hudActive;
            if (!onMap)
            {
                if (LandscapeLeftHandle != null) LandscapeLeftHandle.Visibility = Visibility.Collapsed;
                if (LandscapeRightHandle != null) LandscapeRightHandle.Visibility = Visibility.Collapsed;
                if (LandscapeLeftDrawer != null) LandscapeLeftDrawer.Visibility = Visibility.Collapsed;
                if (LandscapeNavCard != null) LandscapeNavCard.Visibility = Visibility.Collapsed;
                if (LandscapeRightCloseBtn != null) LandscapeRightCloseBtn.Visibility = Visibility.Collapsed;
                if (LandscapeRightFanPanel != null) LandscapeRightFanPanel.Visibility = Visibility.Collapsed;
                if (!_oledActive && !_hudActive && BottomNavBar != null)
                {
                    BottomNavBar.Visibility = Visibility.Visible;
                    BottomNavBar.Height = _isLandscapeMode ? 36 : 44;
                }
                return;
            }

            if (_isLandscapeMode)
            {
                // Exact 1:1 Android landscape map chrome: only symmetrical 3-dot + icon edge handles!
                BottomNavBar.Visibility = Visibility.Collapsed;
                SearchBarPanel.Visibility = Visibility.Collapsed;
                RightRailPanel.Visibility = Visibility.Collapsed;
                if (SearchResultsList != null)
                {
                    SearchResultsList.HorizontalAlignment = HorizontalAlignment.Left;
                    SearchResultsList.Width = 300;
                    SearchResultsList.Margin = new Thickness(14, 12, 0, 0);
                }
                if (RouteCard != null)
                {
                    RouteCard.HorizontalAlignment = HorizontalAlignment.Left;
                    RouteCard.Width = 340;
                    RouteCard.Margin = new Thickness(10, 0, 0, 8);
                }
                if (_navigating)
                {
                    NavTopBanner.Visibility = Visibility.Collapsed;
                    ActiveNavBottomBar.Visibility = Visibility.Collapsed;
                    HomeSpeedBadge.Visibility = Visibility.Collapsed;
                    if (LandscapeNavCard != null) LandscapeNavCard.Visibility = Visibility.Visible;
                    if (LandscapeLeftHandle != null) LandscapeLeftHandle.Visibility = Visibility.Collapsed;
                    if (LandscapeLeftDrawer != null) LandscapeLeftDrawer.Visibility = Visibility.Collapsed;
                }
                else
                {
                    NavTopBanner.Visibility = Visibility.Collapsed;
                    ActiveNavBottomBar.Visibility = Visibility.Collapsed;
                    HomeSpeedBadge.Visibility = Visibility.Collapsed;
                    if (LandscapeNavCard != null) LandscapeNavCard.Visibility = Visibility.Collapsed;
                    if (LandscapeLeftHandle != null)
                        LandscapeLeftHandle.Visibility = (LandscapeLeftDrawer != null && LandscapeLeftDrawer.Visibility == Visibility.Visible) ? Visibility.Collapsed : Visibility.Visible;
                }
                if (LandscapeRightHandle != null)
                    LandscapeRightHandle.Visibility = _rightFanExpanded ? Visibility.Collapsed : Visibility.Visible;
                if (LandscapeRightCloseBtn != null) LandscapeRightCloseBtn.Visibility = Visibility.Collapsed;
                if (LandscapeRightFanPanel != null) LandscapeRightFanPanel.Visibility = _rightFanExpanded ? Visibility.Visible : Visibility.Collapsed;
                if (LandscapeVoiceBtn != null) LandscapeVoiceBtn.Visibility = _navigating ? Visibility.Visible : Visibility.Collapsed;
                if (LandscapeHudBtn != null) LandscapeHudBtn.Visibility = _navigating ? Visibility.Visible : Visibility.Collapsed;
                if (LandscapeHudModeBtn != null) LandscapeHudModeBtn.Visibility = _navigating ? Visibility.Visible : Visibility.Collapsed;
                if (LandscapeThemeIcon != null && ThemeToggleIcon != null) LandscapeThemeIcon.Text = ThemeToggleIcon.Text;
                if (DirectionsFabBtn != null) DirectionsFabBtn.Margin = new Thickness(0, 0, 12, 12);
                if (AltitudeBadge != null) AltitudeBadge.Margin = new Thickness(12, 0, 0, 12);
                if (NorthCompassBtn != null) NorthCompassBtn.Margin = new Thickness(12, 0, 0, 52);
            }
            else
            {
                if (LandscapeLeftHandle != null) LandscapeLeftHandle.Visibility = Visibility.Collapsed;
                if (LandscapeRightHandle != null) LandscapeRightHandle.Visibility = Visibility.Collapsed;
                if (LandscapeLeftDrawer != null) LandscapeLeftDrawer.Visibility = Visibility.Collapsed;
                if (LandscapeNavCard != null) LandscapeNavCard.Visibility = Visibility.Collapsed;
                if (LandscapeRightCloseBtn != null) LandscapeRightCloseBtn.Visibility = Visibility.Collapsed;
                if (LandscapeRightFanPanel != null) LandscapeRightFanPanel.Visibility = Visibility.Collapsed;
                _rightFanExpanded = false;
                if (SearchResultsList != null)
                {
                    SearchResultsList.HorizontalAlignment = HorizontalAlignment.Stretch;
                    SearchResultsList.Width = double.NaN;
                    SearchResultsList.Margin = new Thickness(12, 62, 12, 0);
                }
                if (RouteCard != null)
                {
                    RouteCard.HorizontalAlignment = HorizontalAlignment.Stretch;
                    RouteCard.Width = double.NaN;
                    RouteCard.Margin = new Thickness(8, 0, 8, 48);
                }
                if (RightRailPanel != null)
                {
                    RightRailPanel.Visibility = Visibility.Visible;
                    if (_navigating)
                    {
                        RightRailPanel.VerticalAlignment = VerticalAlignment.Bottom;
                        RightRailPanel.Margin = new Thickness(0, 0, 8, 92);
                    }
                    else
                    {
                        RightRailPanel.VerticalAlignment = VerticalAlignment.Center;
                        RightRailPanel.Margin = new Thickness(0, 0, 8, 0);
                    }
                }
                if (NorthCompassBtn != null) NorthCompassBtn.Margin = new Thickness(10, 0, 0, _navigating ? 156 : 136);
                if (DirectionsFabBtn != null) DirectionsFabBtn.Margin = new Thickness(0, 0, 10, 62);
                if (AltitudeBadge != null) AltitudeBadge.Margin = new Thickness(10, 0, 0, 78);
                if (_navigating)
                {
                    NavTopBanner.Visibility = Visibility.Visible;
                    ActiveNavBottomBar.Visibility = Visibility.Visible;
                    HomeSpeedBadge.Visibility = Visibility.Visible;
                    BottomNavBar.Visibility = Visibility.Collapsed;
                    SearchBarPanel.Visibility = Visibility.Collapsed;
                }
                else
                {
                    NavTopBanner.Visibility = Visibility.Collapsed;
                    ActiveNavBottomBar.Visibility = Visibility.Collapsed;
                    HomeSpeedBadge.Visibility = Visibility.Collapsed;
                    BottomNavBar.Visibility = Visibility.Visible;
                    BottomNavBar.Height = 44;

                    SearchBarPanel.Visibility = Visibility.Visible;
                    SearchBarPanel.HorizontalAlignment = HorizontalAlignment.Stretch;
                    SearchBarPanel.Width = double.NaN;
                    SearchBarPanel.Margin = new Thickness(10, 6, 10, 0);
                    if (QuickSearchStrip != null) QuickSearchStrip.Visibility = Visibility.Visible;
                }
            }
        }

        private void CloseLandscapeDrawers()
        {
            if (!_isLandscapeMode) return;
            if (LandscapeLeftDrawer.Visibility == Visibility.Visible || _rightFanExpanded)
            {
                LandscapeLeftDrawer.Visibility = Visibility.Collapsed;
                _rightFanExpanded = false;
                ApplyOrientationChrome();
            }
        }

        private void OpenLandscapeLeftDrawer_Tapped(object sender, Windows.UI.Xaml.Input.TappedRoutedEventArgs e)
        {
            LandscapeLeftDrawer.Visibility = Visibility.Visible;
            ApplyOrientationChrome();
        }

        private void OpenLandscapeLeftDrawer_Click(object sender, RoutedEventArgs e)
        {
            LandscapeLeftDrawer.Visibility = Visibility.Visible;
            ApplyOrientationChrome();
        }

        private void OpenLandscapeRightFan_Tapped(object sender, Windows.UI.Xaml.Input.TappedRoutedEventArgs e)
        {
            _rightFanExpanded = true;
            ApplyOrientationChrome();
        }

        private void OpenLandscapeRightFan_Click(object sender, RoutedEventArgs e)
        {
            _rightFanExpanded = true;
            ApplyOrientationChrome();
        }

        private void CloseLandscapeDrawers_Click(object sender, RoutedEventArgs e)
        {
            CloseLandscapeDrawers();
        }

        private void FocusLandscapeSearch_Tapped(object sender, Windows.UI.Xaml.Input.TappedRoutedEventArgs e)
        {
            LandscapeLeftDrawer.Visibility = Visibility.Collapsed;
            SearchBarPanel.Visibility = Visibility.Visible;
            SearchBox.Focus(FocusState.Programmatic);
        }

        private void PivotToMap_Tapped(object sender, Windows.UI.Xaml.Input.TappedRoutedEventArgs e) { TabMap_Click(sender, null); }
        private void PivotToSaved_Tapped(object sender, Windows.UI.Xaml.Input.TappedRoutedEventArgs e) { TabSaved_Click(sender, null); }
        private void PivotToSettings_Tapped(object sender, Windows.UI.Xaml.Input.TappedRoutedEventArgs e) { TabSettings_Click(sender, null); }


        private void MainPage_BackRequested(object sender, Windows.UI.Core.BackRequestedEventArgs e)
        {
            if (HudOverlay != null && HudOverlay.Visibility == Visibility.Visible)
            {
                ExitHud_Click(this, null);
                e.Handled = true;
                return;
            }
            if (OledOverlay.Visibility == Visibility.Visible)
            {
                ExitOled_Click(this, null);
                e.Handled = true;
                return;
            }
            if (QuickVoiceOverlay.Visibility == Visibility.Visible)
            {
                QuickVoiceOverlay.Visibility = Visibility.Collapsed;
                e.Handled = true;
                return;
            }
            if (LandscapeLeftDrawer.Visibility == Visibility.Visible || _rightFanExpanded)
            {
                CloseLandscapeDrawers();
                e.Handled = true;
                return;
            }
            if (TimelineOverlay.Visibility == Visibility.Visible)
            {
                TimelineOverlay.Visibility = Visibility.Collapsed;
                e.Handled = true;
                return;
            }
            if (DirectionsPlannerOverlay.Visibility == Visibility.Visible)
            {
                DirectionsPlannerOverlay.Visibility = Visibility.Collapsed;
                e.Handled = true;
                return;
            }
            if (MapTab.Visibility != Visibility.Visible)
            {
                TabMap_Click(this, null);
                e.Handled = true;
                return;
            }
            if (RouteCard.Visibility == Visibility.Visible && ActiveNavBottomBar.Visibility != Visibility.Visible)
            {
                RouteCard.Visibility = Visibility.Collapsed;
                e.Handled = true;
            }
        }


        private string FormatArrivalClock(double seconds)
        {
            double safeSec = Math.Max(60.0, seconds);
            string clk = DateTime.Now.AddSeconds(safeSec).ToString("HH:mm", CultureInfo.InvariantCulture);
            int days = (int)(safeSec / 86400.0);
            return days >= 1 ? (clk + " (+" + days + "d)") : clk;
        }

        private void OpenNearbyPopup_Click(object sender, RoutedEventArgs e)
        {
            NearbyQuickSearchOverlay.Visibility = Visibility.Visible;
        }

        // ---- BORDERLESS DIRECTIONS PLANNER (Online + Offline) ----
        private void OpenDirectionsPlanner_Click(object sender, RoutedEventArgs e)
        {
            _plannerOrigin = null;
            _plannerDest = null;
            _plannerResults.Clear();
            PlannerOriginBox.Text = "";
            PlannerDestBox.Text = "";
            PlannerResultsList.ItemsSource = null;
            PlannerGoBtn.Visibility = Visibility.Collapsed;
            DirectionsPlannerOverlay.Visibility = Visibility.Visible;
        }

        private void CloseDirectionsPlanner_Click(object sender, RoutedEventArgs e)
        {
            DirectionsPlannerOverlay.Visibility = Visibility.Collapsed;
        }

        private void PlannerOriginBox_KeyDown(object sender, Windows.UI.Xaml.Input.KeyRoutedEventArgs e)
        {
            if (e.Key == Windows.System.VirtualKey.Enter) PlannerSearchOrigin_Click(sender, new RoutedEventArgs());
        }

        private void PlannerDestBox_KeyDown(object sender, Windows.UI.Xaml.Input.KeyRoutedEventArgs e)
        {
            if (e.Key == Windows.System.VirtualKey.Enter) PlannerSearchDest_Click(sender, new RoutedEventArgs());
        }

        private async void PlannerSearchOrigin_Click(object sender, RoutedEventArgs e)
        {
            _plannerEditingOrigin = true;
            await RunPlannerSearchAsync(PlannerOriginBox.Text);
        }

        private async void PlannerSearchDest_Click(object sender, RoutedEventArgs e)
        {
            _plannerEditingOrigin = false;
            await RunPlannerSearchAsync(PlannerDestBox.Text);
        }

        private async Task RunPlannerSearchAsync(string query)
        {
            string q = (query ?? "").Trim();
            var list = new List<PlaceItem>();
            if (!string.IsNullOrEmpty(q))
            {
                try
                {
                    var online = await _net.SearchAsync(q, _curLat, _curLon, GetTomTomKey());
                    if (online != null) list.AddRange(online);
                }
                catch { }
                foreach (var sp in _savedPlaces)
                {
                    if ((sp.Name ?? "").IndexOf(q, StringComparison.OrdinalIgnoreCase) >= 0 &&
                        !list.Any(x => string.Equals(x.Name, sp.Name, StringComparison.OrdinalIgnoreCase)))
                        list.Add(new PlaceItem { Name = sp.Name, Subtitle = "Saved offline", Lat = sp.Lat, Lon = sp.Lon });
                }
            }
            _plannerResults = list.Take(8).ToList();
            PlannerResultsList.ItemsSource = _plannerResults;
        }

        private void PlannerResultsList_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            var picked = PlannerResultsList.SelectedItem as PlaceItem;
            if (picked == null) return;
            if (_plannerEditingOrigin)
            {
                _plannerOrigin = picked;
                PlannerOriginBox.Text = picked.Name;
            }
            else
            {
                _plannerDest = picked;
                PlannerDestBox.Text = picked.Name;
            }
            PlannerResultsList.SelectedItem = null;
            PlannerResultsList.ItemsSource = null;
            PlannerGoBtn.Visibility = _plannerDest != null ? Visibility.Visible : Visibility.Collapsed;
        }

        private async void PlannerGo_Click(object sender, RoutedEventArgs e)
        {
            if (_plannerDest == null) return;
            DirectionsPlannerOverlay.Visibility = Visibility.Collapsed;
            _customStartPlace = _plannerOrigin;
            if (StartLocationLabel != null)
                StartLocationLabel.Text = _customStartPlace != null ? ("From: " + _customStartPlace.Name) : "From: Your location";
            _selectedPlace = _plannerDest;
            ShowMapStatus("Working out the best way there...");
            _currentRoute = await _net.CalculateRouteAsync(RouteOriginLat(), RouteOriginLon(), _selectedPlace.Lat, _selectedPlace.Lon, _travelMode, GetTomTomKey());
            if (_currentRoute != null)
            {
                RouteTitleText.Text = _selectedPlace.Name;
                RouteMetaText.Text = FormatDurationClean(_currentRoute.TotalDurationSeconds) + " \u00B7 " + FormatDistanceClean(_currentRoute.TotalDistanceMeters) + " \u00B7 " + FormatArrivalClock(_currentRoute.TotalDurationSeconds);
                RouteCard.Visibility = Visibility.Visible;
                _viewLat = _selectedPlace.Lat;
                _viewLon = _selectedPlace.Lon;
                SyncMapStateToJs();
                ShowMapStatus("Route ready");
            }
            else
            {
                ShowMapStatus("Couldn't find a route right now");
            }
        }

        // ---- 5-TAB ON-DEVICE TIMELINE & ODOMETER FUEL LOGBOOK ----
        private void OpenTimeline_Click(object sender, RoutedEventArgs e)
        {
            TimelineOverlay.Visibility = Visibility.Visible;
            TimelineStatusText.Visibility = Visibility.Collapsed;
            RenderTimelineTab();
        }

        private void CloseTimeline_Click(object sender, RoutedEventArgs e)
        {
            TimelineOverlay.Visibility = Visibility.Collapsed;
        }

        private void TimelineToggleActive_Click(object sender, RoutedEventArgs e)
        {
            _timeline.Enabled = !_timeline.Enabled;
            RenderTimelineTab();
        }

        private void TimelineTab_Click(object sender, RoutedEventArgs e)
        {
            var btn = sender as Button;
            int idx;
            if (btn != null && int.TryParse(btn.Tag as string, out idx))
            {
                _timelineSubTab = idx;
                RenderTimelineTab();
            }
        }

        private void SetTimelineStatus(string msg)
        {
            TimelineStatusText.Text = msg;
            TimelineStatusText.Visibility = string.IsNullOrEmpty(msg) ? Visibility.Collapsed : Visibility.Visible;
        }

        private void RenderTimelineTab()
        {
            TimelineActiveToggleBtn.Content = _timeline.Enabled ? "active" : "paused";
            var white = new Windows.UI.Xaml.Media.SolidColorBrush(Windows.UI.Colors.White);
            var muted = new Windows.UI.Xaml.Media.SolidColorBrush(Windows.UI.Color.FromArgb(110, 255, 255, 255));
            Button[] tabs = new Button[] { TlTabDayBtn, TlTabTripsBtn, TlTabInsightsBtn, TlTabPlacesBtn, TlTabCitiesBtn };
            for (int i = 0; i < tabs.Length; i++)
            {
                tabs[i].Foreground = (i == _timelineSubTab) ? white : muted;
                tabs[i].FontWeight = (i == _timelineSubTab) ? Windows.UI.Text.FontWeights.Normal : Windows.UI.Text.FontWeights.Light;
            }

            TimelineContentPanel.Children.Clear();
            var cardBg = new Windows.UI.Xaml.Media.SolidColorBrush(Windows.UI.Color.FromArgb(255, 16, 18, 22));
            var pillBg = new Windows.UI.Xaml.Media.SolidColorBrush(Windows.UI.Color.FromArgb(255, 26, 29, 34));
            var subBrush = new Windows.UI.Xaml.Media.SolidColorBrush(Windows.UI.Color.FromArgb(165, 255, 255, 255));

            if (_timelineSubTab == 0) // DAY
            {
                DateTime targetDay = DateTime.Now.AddDays(_timelineDayOffset);
                string dayKey = targetDay.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture);
                string dayLbl = _timelineDayOffset == 0 ? "today" : (_timelineDayOffset == -1 ? "yesterday" : targetDay.ToString("ddd, d MMM", CultureInfo.InvariantCulture).ToLowerInvariant());

                var navRow = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 0, 0, 10) };
                var prevBtn = new Button { Content = "<", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), Padding = new Thickness(12, 4, 12, 4), Margin = new Thickness(0, 0, 8, 0) };
                prevBtn.Click += (s, a) => { _timelineDayOffset -= 1; RenderTimelineTab(); };
                navRow.Children.Add(prevBtn);
                navRow.Children.Add(new TextBlock { Text = dayLbl, Foreground = white, FontSize = 16, FontWeight = Windows.UI.Text.FontWeights.Light, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 0, 8, 0) });
                var nextBtn = new Button { Content = ">", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), Padding = new Thickness(12, 4, 12, 4), Margin = new Thickness(0, 0, 12, 0) };
                nextBtn.Click += (s, a) => { if (_timelineDayOffset < 0) { _timelineDayOffset += 1; RenderTimelineTab(); } };
                navRow.Children.Add(nextBtn);
                var clearDayBtn = new Button { Content = "clear day", Background = pillBg, Foreground = subBrush, BorderThickness = new Thickness(0), FontSize = 12, Padding = new Thickness(10, 4, 10, 4) };
                clearDayBtn.Click += (s, a) => { int n = _timeline.DeleteDay(dayKey); SetTimelineStatus(n > 0 ? ("Cleared " + n + " trip(s)") : "Nothing to clear"); RenderTimelineTab(); };
                navRow.Children.Add(clearDayBtn);
                TimelineContentPanel.Children.Add(navRow);

                var dayItems = _timeline.Entries.Where(x => TimelineService.DateKeyFromMs(x.StartMs) == dayKey).ToList();
                if (dayItems.Count == 0)
                    TimelineContentPanel.Children.Add(new TextBlock { Text = "No trips recorded for " + dayLbl + ".", Foreground = subBrush, FontSize = 13, Margin = new Thickness(0, 8, 0, 0) });
                else
                    foreach (var item in dayItems) TimelineContentPanel.Children.Add(BuildTimelineCard(item, TimelineService.TimeFromMs(item.StartMs) + " - " + TimelineService.TimeFromMs(item.EndMs), cardBg, pillBg, white, subBrush));
            }
            else if (_timelineSubTab == 1) // TRIPS
            {
                if (_timeline.Entries.Count == 0)
                    TimelineContentPanel.Children.Add(new TextBlock { Text = "Complete a navigation trip to see your private on-device log.", Foreground = subBrush, FontSize = 13 });
                else
                    foreach (var item in _timeline.Entries) TimelineContentPanel.Children.Add(BuildTimelineCard(item, TimelineService.DateTimeShortFromMs(item.StartMs), cardBg, pillBg, white, subBrush));
            }
            else if (_timelineSubTab == 2) // INSIGHTS + FUEL LOGBOOK + MANUAL PRIVACY
            {
                double driveKm = _timeline.Entries.Where(x => x.Mode == "Drive").Sum(x => x.DistanceKm);
                double bikeKm = _timeline.Entries.Where(x => x.Mode == "Bike" || x.Mode == "Motorcycle").Sum(x => x.DistanceKm);
                double walkKm = _timeline.Entries.Where(x => x.Mode == "Walk").Sum(x => x.DistanceKm);
                int totalMin = _timeline.Entries.Sum(x => x.DurationMin);
                int oledMin = _timeline.Entries.Sum(x => x.OledMinutes);

                var statsCard = new Border { Background = cardBg, Padding = new Thickness(12), Margin = new Thickness(0, 0, 0, 10) };
                var st = new StackPanel();
                st.Children.Add(new TextBlock { Text = "ALL-TIME ON-DEVICE SUMMARY", Foreground = subBrush, FontSize = 10, CharacterSpacing = 120 });
                st.Children.Add(new TextBlock { Text = string.Format(CultureInfo.InvariantCulture, "{0:0.0} km \u00B7 {1} hr {2} min", driveKm + bikeKm + walkKm, totalMin / 60, totalMin % 60), Foreground = white, FontSize = 22, FontWeight = Windows.UI.Text.FontWeights.Light, Margin = new Thickness(0, 4, 0, 2) });
                st.Children.Add(new TextBlock { Text = string.Format(CultureInfo.InvariantCulture, "drive {0:0.0} km \u00B7 bike {1:0.0} km \u00B7 walk {2:0.0} km \u00B7 ~{3} min OLED", driveKm, bikeKm, walkKm, oledMin), Foreground = subBrush, FontSize = 12 });
                statsCard.Child = st;
                TimelineContentPanel.Children.Add(statsCard);

                var sortedFuel = _timeline.FuelLogs.OrderBy(f => f.OdometerKm).ToList();
                double totalLiters = sortedFuel.Sum(f => f.Liters);
                double totalSpend = sortedFuel.Sum(f => f.TotalCostInr);
                double odoSpan = sortedFuel.Count >= 2 ? Math.Max(0.0, sortedFuel[sortedFuel.Count - 1].OdometerKm - sortedFuel[0].OdometerKm) : 0.0;
                double fuelAfterFirst = sortedFuel.Count >= 2 ? sortedFuel.Skip(1).Sum(f => f.Liters) : 0.0;
                double avgKmL = (odoSpan > 1.0 && fuelAfterFirst > 0.1) ? (odoSpan / fuelAfterFirst) : 0.0;
                double costPerKm = (odoSpan > 1.0 && totalSpend > 0.0) ? (sortedFuel.Skip(1).Sum(f => f.TotalCostInr) / odoSpan) : 0.0;

                var fuelCard = new Border { Background = cardBg, Padding = new Thickness(12), Margin = new Thickness(0, 0, 0, 10) };
                var fs = new StackPanel();
                fs.Children.Add(new TextBlock { Text = "ODOMETER FUEL LOGBOOK", Foreground = subBrush, FontSize = 10, CharacterSpacing = 120 });
                string fuelHeadline = avgKmL > 0.0
                    ? string.Format(CultureInfo.InvariantCulture, "{0:0.0} km/L avg \u00B7 \u20B9{1:0.00}/km \u00B7 \u20B9{2:0} total", avgKmL, costPerKm, totalSpend)
                    : (sortedFuel.Count == 0 ? "Log odometer + liters + \u20B9 below" : string.Format(CultureInfo.InvariantCulture, "{0:0.0} L \u00B7 \u20B9{1:0} (add 1 more for km/L)", totalLiters, totalSpend));
                fs.Children.Add(new TextBlock { Text = fuelHeadline, Foreground = white, FontSize = 15, FontWeight = Windows.UI.Text.FontWeights.Light, Margin = new Thickness(0, 4, 0, 8) });

                var odoBox = new TextBox { PlaceholderText = "odometer (km), e.g. 14520", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), Margin = new Thickness(0, 0, 0, 6) };
                var litBox = new TextBox { PlaceholderText = "liters, e.g. 8.5", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), Margin = new Thickness(0, 0, 0, 6) };
                var costBox = new TextBox { PlaceholderText = "cost (\u20B9), e.g. 892", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), Margin = new Thickness(0, 0, 0, 6) };
                var addFuelBtn = new Button { Content = "+ save fill-up", Background = white, Foreground = new Windows.UI.Xaml.Media.SolidColorBrush(Windows.UI.Colors.Black), BorderThickness = new Thickness(0), FontSize = 12, Padding = new Thickness(12, 6, 12, 6), Margin = new Thickness(0, 0, 0, 8) };
                addFuelBtn.Click += (s, a) =>
                {
                    double o, l, c;
                    if (double.TryParse(odoBox.Text, NumberStyles.Any, CultureInfo.InvariantCulture, out o) &&
                        double.TryParse(litBox.Text, NumberStyles.Any, CultureInfo.InvariantCulture, out l) &&
                        double.TryParse(costBox.Text, NumberStyles.Any, CultureInfo.InvariantCulture, out c))
                    {
                        _timeline.AddFuelFillUp(o, l, c);
                        SetTimelineStatus("Fill-up saved");
                        RenderTimelineTab();
                    }
                    else SetTimelineStatus("Enter valid odometer, liters & cost");
                };
                fs.Children.Add(odoBox);
                fs.Children.Add(litBox);
                fs.Children.Add(costBox);
                fs.Children.Add(addFuelBtn);

                foreach (var f in _timeline.FuelLogs.Take(6))
                {
                    var fRow = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 2, 0, 2) };
                    fRow.Children.Add(new TextBlock { Text = string.Format(CultureInfo.InvariantCulture, "{0:0} km \u00B7 {1:0.00} L \u00B7 \u20B9{2:0}", f.OdometerKm, f.Liters, f.TotalCostInr), Foreground = subBrush, FontSize = 12, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 0, 10, 0) });
                    string fid = f.Id;
                    var fDel = new Button { Content = "del", Background = pillBg, Foreground = subBrush, BorderThickness = new Thickness(0), FontSize = 11, Padding = new Thickness(6, 2, 6, 2) };
                    fDel.Click += (s, a) => { _timeline.DeleteFuelFillUp(fid); RenderTimelineTab(); };
                    fRow.Children.Add(fDel);
                    fs.Children.Add(fRow);
                }
                fuelCard.Child = fs;
                TimelineContentPanel.Children.Add(fuelCard);

                var privCard = new Border { Background = cardBg, Padding = new Thickness(12), Margin = new Thickness(0, 0, 0, 10) };
                var ps = new StackPanel();
                ps.Children.Add(new TextBlock { Text = "MANUAL PRIVACY & EXPORT (100% LOCAL)", Foreground = subBrush, FontSize = 10, CharacterSpacing = 120, Margin = new Thickness(0, 0, 0, 8) });
                var row1 = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 0, 0, 6) };
                var d3 = new Button { Content = "delete > 3 mo", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), FontSize = 12, Padding = new Thickness(10, 6, 10, 6), Margin = new Thickness(0, 0, 6, 0) };
                d3.Click += (s, a) => { int n = _timeline.ManualDeleteOlderThan(3); SetTimelineStatus("Deleted " + n + " older trip(s)"); RenderTimelineTab(); };
                var d12 = new Button { Content = "delete > 12 mo", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), FontSize = 12, Padding = new Thickness(10, 6, 10, 6) };
                d12.Click += (s, a) => { int n = _timeline.ManualDeleteOlderThan(12); SetTimelineStatus("Deleted " + n + " older trip(s)"); RenderTimelineTab(); };
                row1.Children.Add(d3);
                row1.Children.Add(d12);
                ps.Children.Add(row1);
                var row2 = new StackPanel { Orientation = Orientation.Horizontal };
                var expGpx = new Button { Content = "export gpx", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), FontSize = 12, Padding = new Thickness(10, 6, 10, 6), Margin = new Thickness(0, 0, 6, 0) };
                expGpx.Click += async (s, a) => { SetTimelineStatus(await _timeline.ExportLocalAsync("gpx")); };
                var expJson = new Button { Content = "export json", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), FontSize = 12, Padding = new Thickness(10, 6, 10, 6) };
                expJson.Click += async (s, a) => { SetTimelineStatus(await _timeline.ExportLocalAsync("json")); };
                row2.Children.Add(expGpx);
                row2.Children.Add(expJson);
                ps.Children.Add(row2);
                privCard.Child = ps;
                TimelineContentPanel.Children.Add(privCard);
            }
            else if (_timelineSubTab == 3) // PLACES
            {
                var groups = _timeline.Entries.GroupBy(x => (x.PlaceName ?? "").ToLowerInvariant()).OrderByDescending(g => g.Count()).ToList();
                if (groups.Count == 0)
                    TimelineContentPanel.Children.Add(new TextBlock { Text = "Visited places appear automatically after trips.", Foreground = subBrush, FontSize = 13 });
                else
                {
                    foreach (var g in groups)
                    {
                        var first = g.First();
                        var b = new Border { Background = cardBg, Padding = new Thickness(12), Margin = new Thickness(0, 0, 0, 8) };
                        var sp = new StackPanel();
                        sp.Children.Add(new TextBlock { Text = first.PlaceName, Foreground = white, FontSize = 16, FontWeight = Windows.UI.Text.FontWeights.Light });
                        sp.Children.Add(new TextBlock { Text = g.Count() + " visit(s) \u00B7 " + first.CityName + " \u00B7 tap to route", Foreground = subBrush, FontSize = 12 });
                        b.Child = sp;
                        var targetPlace = new PlaceItem { Name = first.PlaceName, Subtitle = first.CityName, Lat = first.Lat, Lon = first.Lon };
                        b.Tapped += async (s, a) =>
                        {
                            CloseTimeline_Click(this, new RoutedEventArgs());
                            TabMap_Click(this, new RoutedEventArgs());
                            _selectedPlace = targetPlace;
                            _viewLat = targetPlace.Lat;
                            _viewLon = targetPlace.Lon;
                            _zoom = 14;
                            SyncMapStateToJs();
                            RouteCard.Visibility = Visibility.Visible;
                            RouteTitleText.Text = targetPlace.Name;
                            RouteMetaText.Text = "Working out the best way there";
                            _currentRoute = await _net.CalculateRouteAsync(RouteOriginLat(), RouteOriginLon(), targetPlace.Lat, targetPlace.Lon, _travelMode, GetTomTomKey());
                            if (_currentRoute != null)
                            {
                                SyncMapStateToJs();
                                RouteMetaText.Text = FormatDurationClean(_currentRoute.TotalDurationSeconds) + " \u00B7 " + FormatDistanceClean(_currentRoute.TotalDistanceMeters) + " \u00B7 " + _currentRoute.SourceLabel;
                            }
                        };
                        TimelineContentPanel.Children.Add(b);
                    }
                }
            }
            else // CITIES
            {
                var groups = _timeline.Entries.Where(x => !string.IsNullOrWhiteSpace(x.CityName)).GroupBy(x => x.CityName.ToLowerInvariant()).OrderByDescending(g => g.Count()).ToList();
                if (groups.Count == 0)
                    TimelineContentPanel.Children.Add(new TextBlock { Text = "Cities you visit appear here automatically.", Foreground = subBrush, FontSize = 13 });
                else
                {
                    foreach (var g in groups)
                    {
                        var first = g.First();
                        double km = g.Sum(x => x.DistanceKm);
                        var b = new Border { Background = cardBg, Padding = new Thickness(12), Margin = new Thickness(0, 0, 0, 8) };
                        var sp = new StackPanel();
                        sp.Children.Add(new TextBlock { Text = first.CityName, Foreground = white, FontSize = 16, FontWeight = Windows.UI.Text.FontWeights.Light });
                        sp.Children.Add(new TextBlock { Text = string.Format(CultureInfo.InvariantCulture, "{0} trip(s) \u00B7 {1:0.0} km", g.Count(), km), Foreground = subBrush, FontSize = 12 });
                        b.Child = sp;
                        TimelineContentPanel.Children.Add(b);
                    }
                }
            }
        }

        private Border BuildTimelineCard(TimelineEntryItem e, string timeLabel, Windows.UI.Xaml.Media.Brush cardBg, Windows.UI.Xaml.Media.Brush pillBg, Windows.UI.Xaml.Media.Brush white, Windows.UI.Xaml.Media.Brush subBrush)
        {
            var b = new Border { Background = cardBg, Padding = new Thickness(12), Margin = new Thickness(0, 0, 0, 8) };
            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = e.PlaceName, Foreground = white, FontSize = 16, FontWeight = Windows.UI.Text.FontWeights.Light });
            sp.Children.Add(new TextBlock { Text = timeLabel + " \u00B7 " + e.Mode, Foreground = subBrush, FontSize = 11 });
            sp.Children.Add(new TextBlock { Text = e.Summary, Foreground = white, FontSize = 13, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 4, 0, 4) });
            if (!string.IsNullOrWhiteSpace(e.Note))
                sp.Children.Add(new TextBlock { Text = "note: " + e.Note, Foreground = subBrush, FontSize = 12, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 4) });

            var noteBox = new TextBox { PlaceholderText = "add/edit note...", Text = e.Note ?? "", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), FontSize = 12, Margin = new Thickness(0, 2, 0, 6) };
            sp.Children.Add(noteBox);

            var actions = new StackPanel { Orientation = Orientation.Horizontal };
            string eid = e.Id;
            var saveNote = new Button { Content = "save note", Background = pillBg, Foreground = white, BorderThickness = new Thickness(0), FontSize = 11, Padding = new Thickness(8, 4, 8, 4), Margin = new Thickness(0, 0, 6, 0) };
            saveNote.Click += (s, a) => { _timeline.UpdateNote(eid, noteBox.Text); SetTimelineStatus("Note saved"); RenderTimelineTab(); };
            var delBtn = new Button { Content = "delete", Background = pillBg, Foreground = subBrush, BorderThickness = new Thickness(0), FontSize = 11, Padding = new Thickness(8, 4, 8, 4) };
            delBtn.Click += (s, a) => { _timeline.DeleteEntry(eid); RenderTimelineTab(); };
            actions.Children.Add(saveNote);
            actions.Children.Add(delBtn);
            sp.Children.Add(actions);

            b.Child = sp;
            return b;
        }

}
}
