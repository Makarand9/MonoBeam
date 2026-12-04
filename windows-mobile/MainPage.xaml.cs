using System;
using System.Collections.Generic;
using System.Linq;
using System.Runtime.InteropServices.WindowsRuntime;
using Windows.Devices.Geolocation;
using Windows.Graphics.Imaging;
using Windows.Media.SpeechRecognition;
using Windows.Storage;
using Windows.Storage.Streams;
using Windows.System.Display;
using Windows.UI;
using Windows.UI.Core;
using Windows.UI.Xaml;
using Windows.UI.Xaml.Controls;
using Windows.UI.Xaml.Controls.Maps;
using Windows.UI.Xaml.Input;
using Windows.UI.Xaml.Media;
using MonoBeamW10M.Services;

namespace MonoBeamW10M
{
    public sealed partial class MainPage : Page
    {
        private readonly MonoBeamNetworkService _net = new MonoBeamNetworkService();
        private MonoBeamAudioService _audio;
        private Geolocator _geolocator;
        private DisplayRequest _displayRequest;

        private bool _isDark = true;
        private bool _navigating = false;
        private string _travelMode = "Drive";
        private bool _useMiles = false;
        private bool _speedAlertEnabled = true;
        private int _speedLimitKmh = 80;
        private int _voiceModeIdx = 0; // 0=Voice+Chimes, 1=Chimes, 2=Muted
        private List<PlaceItem> _savedPlaces = new List<PlaceItem>();
        private double _curLat = 19.8762;
        private double _curLon = 75.3433;
        private PlaceItem _selectedPlace;
        private NavRouteResult _currentRoute;
        private MapIcon _myLocationPin;

        private List<OfflineRegionItem> _allIndiaPacks = new List<OfflineRegionItem>();
        private int _offlineLevel = 0; // 0=Downloaded, 1=World, 2=Continent, 3=Country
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

        public MainPage()
        {
            this.InitializeComponent();
            _audio = new MonoBeamAudioService(VoicePlayer, ChimePlayer);
            LoadSettings();
            ApplyMapTiles();
            MainMap.Center = new Geopoint(new BasicGeoposition { Latitude = _curLat, Longitude = _curLon });
            InitLocation();
        }

        private void LoadSettings()
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            if (local.ContainsKey("TomTomKey")) TomTomKeyBox.Text = local["TomTomKey"] as string ?? "";
            if (local.ContainsKey("LiveTraffic")) TrafficToggle.IsOn = (bool)local["LiveTraffic"];
            if (local.ContainsKey("DarkTheme")) _isDark = (bool)local["DarkTheme"];
            if (local.ContainsKey("WifiAutoUpdate")) WifiAutoUpdateToggle.IsOn = (bool)local["WifiAutoUpdate"];
            DarkThemeToggle.IsOn = _isDark;
            ThemeToggleBtn.Content = _isDark ? "Dark" : "Light";
        }

        private string GetTomTomKey()
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            return local.ContainsKey("TomTomKey") ? (local["TomTomKey"] as string ?? "") : "";
        }

        // Uses CustomMapTileDataSource + HttpClient (works reliably on W10M 1511 where WinINet HttpMapTileDataSource shows black!)
        private void ApplyMapTiles()
        {
            MainMap.TileSources.Clear();
            MainMap.Style = MapStyle.None;
            MainMap.ColorScheme = _isDark ? MapColorScheme.Dark : MapColorScheme.Light;
            RootGrid.Background = new SolidColorBrush(_isDark ? Color.FromArgb(255, 17, 19, 22) : Color.FromArgb(255, 244, 244, 242));
            ThemeToggleBtn.Content = _isDark ? "Dark" : "Light";

            bool darkSnapshot = _isDark;
            string ttKey = GetTomTomKey();

            var customBase = new CustomMapTileDataSource();
            customBase.BitmapRequested += async (sender, args) =>
            {
                var deferral = args.Request.GetDeferral();
                try
                {
                    string url;
                    if (!string.IsNullOrWhiteSpace(ttKey))
                    {
                        string style = darkSnapshot ? "night" : "main";
                        url = string.Format("https://api.tomtom.com/map/1/tile/basic/{0}/{1}/{2}/{3}.png?tileSize=256&key={4}",
                            style, args.ZoomLevel, args.X, args.Y, Uri.EscapeDataString(ttKey));
                    }
                    else
                    {
                        string style = darkSnapshot ? "dark_all" : "light_all";
                        url = string.Format("https://a.basemaps.cartocdn.com/{0}/{1}/{2}/{3}.png",
                            style, args.ZoomLevel, args.X, args.Y);
                    }
                    byte[] png = await _net.FetchTileBytesAsync(url);
                    if (png != null && png.Length > 0)
                    {
                        using (var ras = new InMemoryRandomAccessStream())
                        {
                            await ras.WriteAsync(png.AsBuffer());
                            ras.Seek(0);
                            BitmapDecoder dec = await BitmapDecoder.CreateAsync(ras);
                            PixelDataProvider pdp = await dec.GetPixelDataAsync(
                                BitmapPixelFormat.Rgba8, BitmapAlphaMode.Premultiplied,
                                new BitmapTransform { ScaledWidth = 256, ScaledHeight = 256 }, ExifOrientationMode.IgnoreExifOrientation, ColorManagementMode.DoNotColorManage);
                            byte[] pixels = pdp.DetachPixelData();
                            // Desaturate to pure monochrome if TomTom tile
                            if (!string.IsNullOrWhiteSpace(ttKey))
                            {
                                for (int i = 0; i < pixels.Length; i += 4)
                                {
                                    byte lum = (byte)(0.299 * pixels[i] + 0.587 * pixels[i + 1] + 0.114 * pixels[i + 2]);
                                    pixels[i] = lum; pixels[i + 1] = lum; pixels[i + 2] = lum;
                                }
                            }
                            args.Request.PixelData = RandomAccessStreamReference.CreateFromStream(await PixelsToStreamAsync(pixels));
                        }
                    }
                }
                catch { }
                finally { deferral.Complete(); }
            };
            MainMap.TileSources.Add(new MapTileSource(customBase) { AllowOverstretch = true });

            if (TrafficToggle.IsOn && !string.IsNullOrWhiteSpace(ttKey))
            {
                var customTraffic = new CustomMapTileDataSource();
                customTraffic.BitmapRequested += async (sender, args) =>
                {
                    var deferral = args.Request.GetDeferral();
                    try
                    {
                        string url = string.Format("https://api.tomtom.com/traffic/map/4/tile/flow/relative/{0}/{1}/{2}.png?key={3}",
                            args.ZoomLevel, args.X, args.Y, Uri.EscapeDataString(ttKey));
                        byte[] png = await _net.FetchTileBytesAsync(url);
                        if (png != null && png.Length > 0)
                        {
                            using (var ras = new InMemoryRandomAccessStream())
                            {
                                await ras.WriteAsync(png.AsBuffer());
                                ras.Seek(0);
                                BitmapDecoder dec = await BitmapDecoder.CreateAsync(ras);
                                PixelDataProvider pdp = await dec.GetPixelDataAsync(
                                    BitmapPixelFormat.Rgba8, BitmapAlphaMode.Premultiplied,
                                    new BitmapTransform { ScaledWidth = 256, ScaledHeight = 256 }, ExifOrientationMode.IgnoreExifOrientation, ColorManagementMode.DoNotColorManage);
                                args.Request.PixelData = RandomAccessStreamReference.CreateFromStream(await PixelsToStreamAsync(pdp.DetachPixelData()));
                            }
                        }
                    }
                    catch { }
                    finally { deferral.Complete(); }
                };
                MainMap.TileSources.Add(new MapTileSource(customTraffic) { ZIndex = 2 });
            }
        }

        private async System.Threading.Tasks.Task<InMemoryRandomAccessStream> PixelsToStreamAsync(byte[] rgba)
        {
            var outStream = new InMemoryRandomAccessStream();
            await outStream.WriteAsync(rgba.AsBuffer());
            outStream.Seek(0);
            return outStream;
        }

        private async void InitLocation()
        {
            ShowMapStatus("Finding where you are — just a moment");
            try
            {
                var access = await Geolocator.RequestAccessAsync();
                if (access == GeolocationAccessStatus.Allowed)
                {
                    _geolocator = new Geolocator { DesiredAccuracy = PositionAccuracy.High, MovementThreshold = 4 };
                    _geolocator.PositionChanged += Geolocator_PositionChanged;
                    Geoposition pos = await _geolocator.GetGeopositionAsync();
                    UpdatePosition(pos.Coordinate);
                    MainMap.Center = new Geopoint(new BasicGeoposition { Latitude = _curLat, Longitude = _curLon });
                    MainMap.ZoomLevel = 15;
                    MapStatusPill.Visibility = Visibility.Collapsed;
                }
                else
                {
                    ShowMapStatus("Location permission is off");
                }
            }
            catch
            {
                ShowMapStatus("Waiting for GPS signal");
            }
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
            _curLat = coord.Point.Position.Latitude;
            _curLon = coord.Point.Position.Longitude;
            // Guard against double.NaN on W10M when stationary!
            double kmh = (coord.Speed.HasValue && !double.IsNaN(coord.Speed.Value) && !double.IsInfinity(coord.Speed.Value))
                ? Math.Max(0, Math.Round(coord.Speed.Value * 3.6))
                : 0;
            double dispSpd = _useMiles ? Math.Round(kmh * 0.621371) : kmh;
            string unitLbl = _useMiles ? "mph" : "km/h";
            bool over = _speedAlertEnabled && kmh > _speedLimitKmh;
            var ringBrush = new SolidColorBrush(over ? Color.FromArgb(255, 255, 90, 77) : Color.FromArgb(80, 255, 255, 255));
            var txtBrush = new SolidColorBrush(over ? Color.FromArgb(255, 255, 90, 77) : Colors.White);

            HomeSpeedValue.Text = dispSpd.ToString("0");
            HomeSpeedUnit.Text = unitLbl;
            HomeSpeedValue.Foreground = txtBrush;
            HomeSpeedBadge.BorderBrush = ringBrush;

            OledSpeedValue.Text = dispSpd.ToString("0");
            OledSpeedUnit.Text = unitLbl;
            OledSpeedValue.Foreground = txtBrush;
            OledSpeedBadge.BorderBrush = ringBrush;

            if (!_navigating) OledEtaText.Text = dispSpd.ToString("0") + " " + unitLbl;

            var pt = new Geopoint(new BasicGeoposition { Latitude = _curLat, Longitude = _curLon });
            if (_myLocationPin == null)
            {
                _myLocationPin = new MapIcon { Location = pt, Title = "You", NormalizedAnchorPoint = new Windows.Foundation.Point(0.5, 0.5), ZIndex = 5 };
                MainMap.MapElements.Add(_myLocationPin);
            }
            else
            {
                _myLocationPin.Location = pt;
            }

            if (_navigating) MainMap.Center = pt;
        }

        private async void LocateMe_Click(object sender, RoutedEventArgs e)
        {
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
            MainMap.Center = new Geopoint(new BasicGeoposition { Latitude = _curLat, Longitude = _curLon });
            MainMap.ZoomLevel = 15.5;
            ShowMapStatus(string.Format("You: {0:0.0000}, {1:0.0000}", _curLat, _curLon));
        }

        private void ToggleTheme_Click(object sender, RoutedEventArgs e)
        {
            _isDark = !_isDark;
            DarkThemeToggle.IsOn = _isDark;
            ApplicationData.Current.LocalSettings.Values["DarkTheme"] = _isDark;
            ApplyMapTiles();
        }

        private void DarkThemeToggle_Toggled(object sender, RoutedEventArgs e)
        {
            if (_isDark == DarkThemeToggle.IsOn) return;
            _isDark = DarkThemeToggle.IsOn;
            ApplicationData.Current.LocalSettings.Values["DarkTheme"] = _isDark;
            ApplyMapTiles();
        }

        private void TravelModeRadio_Checked(object sender, RoutedEventArgs e)
        {
            var rb = sender as RadioButton;
            if (rb != null && rb.Content != null) _travelMode = rb.Content.ToString();
        }

        private void VoiceModeRadio_Checked(object sender, RoutedEventArgs e)
        {
            if (_audio == null) return;
            _audio.Muted = (VoiceMutedRadio != null && VoiceMutedRadio.IsChecked == true);
            _audio.ChimesOnly = (VoiceChimesRadio != null && VoiceChimesRadio.IsChecked == true);
        }

        private void WifiAutoUpdateToggle_Toggled(object sender, RoutedEventArgs e)
        {
            ApplicationData.Current.LocalSettings.Values["WifiAutoUpdate"] = WifiAutoUpdateToggle.IsOn;
        }

        private async void SearchBox_KeyDown(object sender, KeyRoutedEventArgs e)
        {
            if (e.Key == Windows.System.VirtualKey.Enter) await RunSearchAsync();
        }

        private async void SearchGo_Click(object sender, RoutedEventArgs e) { await RunSearchAsync(); }

        private async System.Threading.Tasks.Task RunSearchAsync()
        {
            var items = await _net.SearchAsync(SearchBox.Text, _curLat, _curLon, GetTomTomKey());
            SearchResultsList.ItemsSource = items;
            SearchResultsList.Visibility = items.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        }

        private async void VoiceSearch_Click(object sender, RoutedEventArgs e)
        {
            try
            {
                var recognizer = new SpeechRecognizer();
                await recognizer.CompileConstraintsAsync();
                SpeechRecognitionResult result = await recognizer.RecognizeWithUIAsync();
                if (!string.IsNullOrWhiteSpace(result.Text))
                {
                    SearchBox.Text = result.Text;
                    await RunSearchAsync();
                }
            }
            catch { }
        }

        private async void SearchResultsList_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            PlaceItem item = SearchResultsList.SelectedItem as PlaceItem;
            if (item == null) return;
            _selectedPlace = item;
            SearchResultsList.Visibility = Visibility.Collapsed;
            RouteCard.Visibility = Visibility.Visible;
            RouteTitleText.Text = item.Name;
            RouteMetaText.Text = "Working out the best way there";

            _currentRoute = await _net.CalculateRouteAsync(_curLat, _curLon, item.Lat, item.Lon, _travelMode, GetTomTomKey());
            if (_currentRoute != null)
            {
                DrawRoute(_currentRoute);
                double km = _currentRoute.TotalDistanceMeters / 1000.0;
                int mins = Math.Max(1, (int)Math.Round(_currentRoute.TotalDurationSeconds / 60.0));
                RouteMetaText.Text = string.Format("{0} min · {1:0.1} km · {2}", mins, km, _currentRoute.SourceLabel);
            }
            else
            {
                RouteMetaText.Text = "Couldn't find a route right now. Check your connection.";
            }
        }

        private void DrawRoute(NavRouteResult route)
        {
            MainMap.MapElements.Clear();
            _myLocationPin = null;
            var line = new MapPolyline
            {
                Path = new Geopath(route.Points),
                StrokeColor = _isDark ? Colors.White : Colors.Black,
                StrokeThickness = 6
            };
            MainMap.MapElements.Add(line);
            if (route.Points.Count > 0)
            {
                MainMap.Center = new Geopoint(route.Points[0]);
                MainMap.ZoomLevel = 14;
            }
        }

        private async void StartStopNav_Click(object sender, RoutedEventArgs e)
        {
            if (!_navigating && _currentRoute != null)
            {
                _navigating = true;
                StartNavBtn.Content = "End navigation";
                SearchBarPanel.Visibility = Visibility.Collapsed;
                MapStatusPill.Visibility = Visibility.Collapsed;
                NavTopBanner.Visibility = Visibility.Visible;
                string first = _currentRoute.Steps.Count > 0 ? _currentRoute.Steps[0].Instruction : "Head out on your route";
                NavInstructionText.Text = first;
                OledStreetText.Text = first;
                int mins = Math.Max(1, (int)Math.Round(_currentRoute.TotalDurationSeconds / 60.0));
                OledDistText.Text = mins + " min";
                OledEtaText.Text = string.Format("{0} min", mins);
                OledSubText.Text = string.Format("{0:0.1} km · {1}", _currentRoute.TotalDistanceMeters / 1000.0, DateTime.Now.AddSeconds(_currentRoute.TotalDurationSeconds).ToString("t"));
                await _audio.SpeakAsync("All set. " + first, "mb_route_ready.wav");
            }
            else
            {
                _navigating = false;
                StartNavBtn.Content = "Start navigation";
                SearchBarPanel.Visibility = Visibility.Visible;
                NavTopBanner.Visibility = Visibility.Collapsed;
            }
        }

        private void SaveCurrentPlace_Click(object sender, RoutedEventArgs e)
        {
            if (_selectedPlace == null) return;
            if (!_savedPlaces.Any(p => p.Name == _selectedPlace.Name)) _savedPlaces.Add(_selectedPlace);
            ApplicationData.Current.LocalSettings.Values["LastSavedPlace"] = _selectedPlace.Name;
            _audio.PlayChime("mb_pack_done.wav");
            ShowMapStatus("Saved " + _selectedPlace.Name);
        }

        private void ClearRoute_Click(object sender, RoutedEventArgs e)
        {
            _navigating = false;
            _currentRoute = null;
            MainMap.MapElements.Clear();
            _myLocationPin = null;
            RouteCard.Visibility = Visibility.Collapsed;
            NavTopBanner.Visibility = Visibility.Collapsed;
            SearchBarPanel.Visibility = Visibility.Visible;
        }

        private void EnterOled_Click(object sender, RoutedEventArgs e)
        {
            OledOverlay.Visibility = Visibility.Visible;
            BottomNavBar.Visibility = Visibility.Collapsed;
            _audio.PlayChime("mb_oled_toggle.wav");
            if (_displayRequest == null)
            {
                _displayRequest = new DisplayRequest();
                _displayRequest.RequestActive();
            }
        }

        private void ExitOled_Click(object sender, RoutedEventArgs e)
        {
            OledOverlay.Visibility = Visibility.Collapsed;
            BottomNavBar.Visibility = Visibility.Visible;
            if (_displayRequest != null)
            {
                _displayRequest.RequestRelease();
                _displayRequest = null;
            }
        }

        private void TabMap_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Visible;
            OfflineTab.Visibility = Visibility.Collapsed;
            SavedTab.Visibility = Visibility.Collapsed;
            SettingsTab.Visibility = Visibility.Collapsed;
        }

        private void TabSaved_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Collapsed;
            OfflineTab.Visibility = Visibility.Collapsed;
            SavedTab.Visibility = Visibility.Visible;
            SettingsTab.Visibility = Visibility.Collapsed;
            SavedListView.ItemsSource = null;
            SavedListView.ItemsSource = _savedPlaces;
            SavedStatusText.Text = _savedPlaces.Count == 0 ? "No saved places yet. Search a spot and tap Save to keep it here." : (_savedPlaces.Count + " saved place(s). Tap one to route.");
        }

        private void SavedListView_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            PlaceItem item = SavedListView.SelectedItem as PlaceItem;
            if (item == null) return;
            SavedListView.SelectedItem = null;
            TabMap_Click(sender, e);
            SearchResultsList.ItemsSource = new List<PlaceItem> { item };
            SearchResultsList.SelectedItem = item;
        }

        private async void TabOffline_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Collapsed;
            OfflineTab.Visibility = Visibility.Visible;
            SavedTab.Visibility = Visibility.Collapsed;
            SettingsTab.Visibility = Visibility.Collapsed;
            if (_allIndiaPacks.Count == 0)
            {
                OfflineStatusText.Text = "Getting the catalogue ready — just a moment";
                _allIndiaPacks = await _net.FetchOfflineCatalogueAsync();
                OfflineStatusText.Text = _allIndiaPacks.Any(p => p.IsDownloaded)
                    ? "Your saved maps are ready offline."
                    : "Nothing downloaded yet. Pick a region and we'll keep it ready offline.";
            }
            ShowOfflineLevel(0);
        }

        private void TabSettings_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Collapsed;
            OfflineTab.Visibility = Visibility.Collapsed;
            SavedTab.Visibility = Visibility.Collapsed;
            SettingsTab.Visibility = Visibility.Visible;
        }

        private void OfflineBrowseWorld_Click(object sender, RoutedEventArgs e) { ShowOfflineLevel(1); }

        private void OfflineBack_Click(object sender, RoutedEventArgs e)
        {
            if (_offlineLevel > 0) ShowOfflineLevel(_offlineLevel - 1);
        }

        private void ShowOfflineLevel(int lvl)
        {
            _offlineLevel = lvl;
            OfflineBackBtn.Visibility = lvl == 0 ? Visibility.Collapsed : Visibility.Visible;
            if (lvl == 0)
            {
                OfflineHeaderText.Text = "Offline maps";
                OfflineListView.ItemsSource = _allIndiaPacks.Where(p => p.IsDownloaded).ToList();
            }
            else if (lvl == 1)
            {
                OfflineHeaderText.Text = "World";
                OfflineListView.ItemsSource = _worldCatalog.Keys.Select(c => new OfflineRegionItem
                {
                    DisplayName = c,
                    IsFolder = true,
                    FolderSubtitle = _worldCatalog[c].Count + " countries ›"
                }).ToList();
            }
            else if (lvl == 2)
            {
                OfflineHeaderText.Text = _selectedContinent;
                var countries = _worldCatalog.ContainsKey(_selectedContinent) ? _worldCatalog[_selectedContinent] : new List<string>();
                OfflineListView.ItemsSource = countries.Select(country => new OfflineRegionItem
                {
                    DisplayName = country,
                    IsFolder = true,
                    FolderSubtitle = country == "India" ? string.Format("{0} states · {1:0.2} GB total ›", _allIndiaPacks.Count, _allIndiaPacks.Sum(p => p.SizeBytes) / (1024.0 * 1024.0 * 1024.0)) : "Packs coming soon ›"
                }).ToList();
            }
            else
            {
                OfflineHeaderText.Text = _selectedCountry;
                if (_selectedCountry == "India")
                {
                    OfflineListView.ItemsSource = _allIndiaPacks;
                }
                else
                {
                    OfflineListView.ItemsSource = new List<OfflineRegionItem>
                    {
                        new OfflineRegionItem { DisplayName = _selectedCountry, IsFolder = true, FolderSubtitle = "Packs will appear here automatically once published." }
                    };
                }
            }
        }

        private async void OfflineListView_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            var sel = OfflineListView.SelectedItem as OfflineRegionItem;
            if (sel == null) return;
            OfflineListView.SelectedItem = null;

            if (_offlineLevel == 1) { _selectedContinent = sel.DisplayName; ShowOfflineLevel(2); return; }
            if (_offlineLevel == 2) { _selectedCountry = sel.DisplayName; ShowOfflineLevel(3); return; }

            if (!_isDownloading && !sel.IsFolder && !string.IsNullOrEmpty(sel.DownloadUrl))
            {
                _isDownloading = true;
                DownloadProgressPanel.Visibility = Visibility.Visible;
                DownloadProgressBar.Value = 0;
                DownloadProgressText.Text = "Getting " + sel.DisplayName + " ready — 0%";
                OfflineStatusText.Text = "Downloading " + sel.DisplayName + " straight to device storage...";

                bool ok = await _net.DownloadOfflinePackAsync(sel, async (pct, doneBytes, totalBytes) =>
                {
                    await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () =>
                    {
                        DownloadProgressBar.Value = pct;
                        DownloadProgressText.Text = string.Format("{0}: {1:0}% ({2:0.1} / {3:0.1} MB)",
                            sel.DisplayName, pct, doneBytes / 1048576.0, totalBytes / 1048576.0);
                    });
                });

                _isDownloading = false;
                DownloadProgressPanel.Visibility = Visibility.Collapsed;
                OfflineStatusText.Text = ok
                    ? ("All set. " + sel.DisplayName + " is ready offline.")
                    : ("Couldn't finish " + sel.DisplayName + " right now. Check your connection.");
                if (ok) _audio.PlayChime("mb_pack_done.wav");
                ShowOfflineLevel(_offlineLevel);
            }
        }

        private void SaveTomTomKey_Click(object sender, RoutedEventArgs e)
        {
            ApplicationData.Current.LocalSettings.Values["TomTomKey"] = (TomTomKeyBox.Text ?? "").Trim();
            ApplyMapTiles();
            _audio.PlayChime("mb_pack_done.wav");
        }

        private void TrafficToggle_Toggled(object sender, RoutedEventArgs e)
        {
            ApplicationData.Current.LocalSettings.Values["LiveTraffic"] = TrafficToggle.IsOn;
            ApplyMapTiles();
        }

        private async void PreviewVoice_Click(object sender, RoutedEventArgs e)
        {
            await _audio.SpeakAsync("All set. MonoBeam is ready.", "mb_route_ready.wav");
        }

        private void QuickMute_Click(object sender, RoutedEventArgs e)
        {
            _voiceModeIdx = (_voiceModeIdx + 1) % 3;
            _audio.Muted = (_voiceModeIdx == 2);
            _audio.ChimesOnly = (_voiceModeIdx == 1);
            QuickMuteBtn.Content = _voiceModeIdx == 0 ? "Voice" : (_voiceModeIdx == 1 ? "Chime" : "Mute");
            if (VoiceBothRadio != null) VoiceBothRadio.IsChecked = (_voiceModeIdx == 0);
            if (VoiceChimesRadio != null) VoiceChimesRadio.IsChecked = (_voiceModeIdx == 1);
            if (VoiceMutedRadio != null) VoiceMutedRadio.IsChecked = (_voiceModeIdx == 2);
        }

        private void UnitRadio_Checked(object sender, RoutedEventArgs e)
        {
            _useMiles = (UnitMiRadio != null && UnitMiRadio.IsChecked == true);
            string u = _useMiles ? "mph" : "km/h";
            if (HomeSpeedUnit != null) HomeSpeedUnit.Text = u;
            if (OledSpeedUnit != null) OledSpeedUnit.Text = u;
        }

        private void SpeedAlertToggle_Toggled(object sender, RoutedEventArgs e)
        {
            _speedAlertEnabled = SpeedAlertToggle.IsOn;
        }

        private void SpeedLimitSlider_ValueChanged(object sender, Windows.UI.Xaml.Controls.Primitives.RangeBaseValueChangedEventArgs e)
        {
            _speedLimitKmh = (int)e.NewValue;
        }

        private async void DeleteOfflinePack_Click(object sender, RoutedEventArgs e)
        {
            var btn = sender as Button;
            string slug = btn != null ? (btn.Tag as string) : null;
            if (string.IsNullOrEmpty(slug)) return;
            var target = _allIndiaPacks.FirstOrDefault(p => p.Slug == slug);
            if (target == null) return;
            bool ok = await _net.DeleteOfflinePackAsync(target);
            OfflineStatusText.Text = ok ? ("Removed " + target.DisplayName + " from this device.") : ("Couldn't remove " + target.DisplayName + ".");
            ShowOfflineLevel(_offlineLevel);
        }
    }
}
