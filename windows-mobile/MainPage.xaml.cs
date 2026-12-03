using System;
using System.Collections.Generic;
using System.Linq;
using Windows.Devices.Geolocation;
using Windows.Media.SpeechRecognition;
using Windows.Storage;
using Windows.System.Display;
using Windows.UI;
using Windows.UI.Core;
using Windows.UI.Xaml;
using Windows.UI.Xaml.Controls;
using Windows.UI.Xaml.Controls.Maps;
using Windows.UI.Xaml.Input;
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
        private double _curLat = 19.8762;
        private double _curLon = 75.3433;
        private PlaceItem _selectedPlace;
        private NavRouteResult _currentRoute;
        private List<OfflineRegionItem> _allIndiaPacks = new List<OfflineRegionItem>();
        private int _offlineLevel = 0; // 0=Downloaded, 1=World, 2=Continent, 3=Country

        public MainPage()
        {
            this.InitializeComponent();
            _audio = new MonoBeamAudioService(VoicePlayer, ChimePlayer);
            LoadSettings();
            ApplyMapTiles();
            InitLocation();
        }

        private void LoadSettings()
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            if (local.ContainsKey("TomTomKey")) TomTomKeyBox.Text = local["TomTomKey"] as string ?? "";
            if (local.ContainsKey("LiveTraffic")) TrafficToggle.IsOn = (bool)local["LiveTraffic"];
        }

        private string GetTomTomKey()
        {
            var local = ApplicationData.Current.LocalSettings.Values;
            return local.ContainsKey("TomTomKey") ? (local["TomTomKey"] as string ?? "") : "";
        }

        private void ApplyMapTiles()
        {
            MainMap.TileSources.Clear();
            MainMap.Style = MapStyle.None;
            MainMap.ColorScheme = _isDark ? MapColorScheme.Dark : MapColorScheme.Light;

            string tileUrl = _isDark
                ? "https://a.basemaps.cartocdn.com/dark_all/{zoomlevel}/{x}/{y}.png"
                : "https://a.basemaps.cartocdn.com/light_all/{zoomlevel}/{x}/{y}.png";
            var baseSrc = new HttpMapTileDataSource(tileUrl);
            MainMap.TileSources.Add(new MapTileSource(baseSrc));

            string ttKey = GetTomTomKey();
            if (TrafficToggle.IsOn && !string.IsNullOrWhiteSpace(ttKey))
            {
                string trafficUrl = "https://api.tomtom.com/traffic/map/4/tile/flow/relative/{zoomlevel}/{x}/{y}.png?key=" + Uri.EscapeDataString(ttKey);
                var trafficSrc = new HttpMapTileDataSource(trafficUrl);
                MainMap.TileSources.Add(new MapTileSource(trafficSrc));
            }
        }

        private async void InitLocation()
        {
            try
            {
                var access = await Geolocator.RequestAccessAsync();
                if (access == GeolocationAccessStatus.Allowed)
                {
                    _geolocator = new Geolocator { DesiredAccuracy = PositionAccuracy.High, MovementThreshold = 4 };
                    _geolocator.PositionChanged += Geolocator_PositionChanged;
                    Geoposition pos = await _geolocator.GetGeopositionAsync();
                    UpdatePosition(pos.Coordinate);
                }
            }
            catch { }
        }

        private async void Geolocator_PositionChanged(Geolocator sender, PositionChangedEventArgs args)
        {
            await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () => UpdatePosition(args.Position.Coordinate));
        }

        private void UpdatePosition(Geocoordinate coord)
        {
            _curLat = coord.Point.Position.Latitude;
            _curLon = coord.Point.Position.Longitude;
            double kmh = coord.Speed.HasValue ? Math.Round(coord.Speed.Value * 3.6) : 0;
            if (!_navigating) OledEtaText.Text = kmh + " km/h";
            if (_navigating)
            {
                MainMap.Center = new Geopoint(new BasicGeoposition { Latitude = _curLat, Longitude = _curLon });
            }
        }

        private void LocateMe_Click(object sender, RoutedEventArgs e)
        {
            MainMap.Center = new Geopoint(new BasicGeoposition { Latitude = _curLat, Longitude = _curLon });
            MainMap.ZoomLevel = 15;
        }

        private void ToggleTheme_Click(object sender, RoutedEventArgs e)
        {
            _isDark = !_isDark;
            ApplyMapTiles();
        }

        private async void SearchBox_KeyDown(object sender, KeyRoutedEventArgs e)
        {
            if (e.Key == Windows.System.VirtualKey.Enter) await RunSearchAsync();
        }

        private async void SearchGo_Click(object sender, RoutedEventArgs e)
        {
            await RunSearchAsync();
        }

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

            _currentRoute = await _net.CalculateRouteAsync(_curLat, _curLon, item.Lat, item.Lon, "Drive", GetTomTomKey());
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
            ApplicationData.Current.LocalSettings.Values["LastSavedPlace"] = _selectedPlace.Name;
            _audio.PlayChime("mb_pack_done.wav");
        }

        private void ClearRoute_Click(object sender, RoutedEventArgs e)
        {
            _navigating = false;
            _currentRoute = null;
            MainMap.MapElements.Clear();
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

        // Bottom Tabs
        private void TabMap_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Visible;
            OfflineTab.Visibility = Visibility.Collapsed;
            SettingsTab.Visibility = Visibility.Collapsed;
        }

        private async void TabOffline_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Collapsed;
            OfflineTab.Visibility = Visibility.Visible;
            SettingsTab.Visibility = Visibility.Collapsed;
            if (_allIndiaPacks.Count == 0)
            {
                OfflineStatusText.Text = "Getting the catalogue ready — just a moment";
                _allIndiaPacks = await _net.FetchOfflineCatalogueAsync();
                OfflineStatusText.Text = "Nothing downloaded yet. Pick a region and we'll keep it ready offline.";
            }
            ShowOfflineLevel(0);
        }

        private void TabSettings_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Collapsed;
            OfflineTab.Visibility = Visibility.Collapsed;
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
                OfflineListView.ItemsSource = new List<OfflineRegionItem>
                {
                    new OfflineRegionItem { DisplayName = "Asia", UpdatedAt = "Continent", SizeBytes = 0 },
                    new OfflineRegionItem { DisplayName = "Europe", UpdatedAt = "Continent", SizeBytes = 0 },
                    new OfflineRegionItem { DisplayName = "North America", UpdatedAt = "Continent", SizeBytes = 0 }
                };
            }
            else if (lvl == 2)
            {
                OfflineHeaderText.Text = "Asia";
                OfflineListView.ItemsSource = new List<OfflineRegionItem>
                {
                    new OfflineRegionItem { DisplayName = "India", UpdatedAt = _allIndiaPacks.Count + " states ready", SizeBytes = 0 }
                };
            }
            else
            {
                OfflineHeaderText.Text = "India";
                OfflineListView.ItemsSource = _allIndiaPacks;
            }
        }

        private async void OfflineListView_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            var sel = OfflineListView.SelectedItem as OfflineRegionItem;
            if (sel == null) return;
            OfflineListView.SelectedItem = null;
            if (_offlineLevel == 1) { ShowOfflineLevel(2); return; }
            if (_offlineLevel == 2) { ShowOfflineLevel(3); return; }
            if (!string.IsNullOrEmpty(sel.DownloadUrl))
            {
                OfflineStatusText.Text = "Getting " + sel.DisplayName + " ready for offline trips — sit back";
                bool ok = await _net.DownloadOfflinePackAsync(sel);
                OfflineStatusText.Text = ok ? ("All set. " + sel.DisplayName + " is ready offline.") : ("Couldn't finish " + sel.DisplayName + " right now.");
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

        private void MuteToggle_Toggled(object sender, RoutedEventArgs e)
        {
            _audio.Muted = MuteToggle.IsOn;
        }

        private async void PreviewVoice_Click(object sender, RoutedEventArgs e)
        {
            await _audio.SpeakAsync("All set. MonoBeam is ready.", "mb_route_ready.wav");
        }
    }
}
