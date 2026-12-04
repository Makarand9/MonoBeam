using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Text;
using Windows.Devices.Geolocation;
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
        private MonoBeamAudioService _audio;
        private Geolocator _geolocator;
        private DisplayRequest _displayRequest;

        private bool _isDark = true;
        private bool _navigating = false;
        private bool _mapHtmlReady = false;
        private string _travelMode = "Drive";
        private bool _useMiles = false;
        private bool _speedAlertEnabled = true;
        private int _speedLimitKmh = 80;
        private int _voiceModeIdx = 0;

        private double _curLat = 19.8762;
        private double _curLon = 75.3433;
        private int _zoom = 13;

        private PlaceItem _selectedPlace;
        private NavRouteResult _currentRoute;
        private List<PlaceItem> _savedPlaces = new List<PlaceItem>();
        private List<OfflineRegionItem> _allIndiaPacks = new List<OfflineRegionItem>();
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

        public MainPage()
        {
            this.InitializeComponent();
            _audio = new MonoBeamAudioService(VoicePlayer, ChimePlayer);
            MapWebView.NavigationCompleted += MapWebView_NavigationCompleted;
            LoadSettings();
            ApplyThemeAndLoadMap();
            InitLocation();
        }

        private void MapWebView_NavigationCompleted(WebView sender, WebViewNavigationCompletedEventArgs args)
        {
            _mapHtmlReady = true;
            SyncMapStateToJs();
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

        // Renders a 100% self-contained HTML5 monochrome slippy-tile map (works on W10M 1511 without any retired Bing token!)
        private void ApplyThemeAndLoadMap()
        {
            Color bg = _isDark ? Color.FromArgb(255, 17, 19, 22) : Color.FromArgb(255, 244, 244, 242);
            Color barBg = _isDark ? Color.FromArgb(238, 20, 22, 25) : Color.FromArgb(245, 255, 255, 255);
            Color barFg = _isDark ? Colors.White : Color.FromArgb(255, 20, 22, 25);

            RootGrid.Background = new SolidColorBrush(bg);
            MapWebView.DefaultBackgroundColor = bg;
            SearchBarPanel.Background = new SolidColorBrush(barBg);
            SearchBox.Foreground = new SolidColorBrush(barFg);
            BottomNavBar.Background = new SolidColorBrush(barBg);
            ThemeToggleBtn.Content = _isDark ? "Dark" : "Light";

            string ttKey = GetTomTomKey();
            bool showTraffic = TrafficToggle.IsOn && !string.IsNullOrWhiteSpace(ttKey);
            string tileTemplate;
            string cssFilter;
            if (!string.IsNullOrWhiteSpace(ttKey))
            {
                string style = _isDark ? "night" : "main";
                tileTemplate = "https://api.tomtom.com/map/1/tile/basic/" + style + "/{z}/{x}/{y}.png?tileSize=256&key=" + Uri.EscapeDataString(ttKey);
                cssFilter = "grayscale(100%) contrast(112%)";
            }
            else
            {
                tileTemplate = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";
                cssFilter = _isDark ? "grayscale(100%) invert(94%) contrast(108%) brightness(92%)" : "grayscale(100%) contrast(105%)";
            }
            string trafficTemplate = showTraffic
                ? ("https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.png?key=" + Uri.EscapeDataString(ttKey))
                : "";
            string bgHex = _isDark ? "#111316" : "#F4F4F2";
            string routeHex = _isDark ? "#FFFFFF" : "#111316";
            string dotStroke = _isDark ? "#000000" : "#FFFFFF";

            string html = BuildSlippyMapHtml(tileTemplate, trafficTemplate, cssFilter, bgHex, routeHex, dotStroke);
            _mapHtmlReady = false;
            MapWebView.NavigateToString(html);
        }

        private string BuildSlippyMapHtml(string tileUrl, string trafficUrl, string cssFilter, string bgHex, string routeHex, string dotStroke)
        {
            string latStr = _curLat.ToString(CultureInfo.InvariantCulture);
            string lonStr = _curLon.ToString(CultureInfo.InvariantCulture);
            return @"<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no'/>
<style>
html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:" + bgHex + @";touch-action:none;}
#tiles{position:absolute;left:0;top:0;width:100%;height:100%;filter:" + cssFilter + @";-webkit-filter:" + cssFilter + @";}
#traffic{position:absolute;left:0;top:0;width:100%;height:100%;pointer-events:none;}
#overlay{position:absolute;left:0;top:0;width:100%;height:100%;pointer-events:none;}
.t{position:absolute;width:256px;height:256px;user-select:none;-webkit-user-drag:none;}
</style></head><body>
<div id='tiles'></div><div id='traffic'></div><canvas id='overlay'></canvas>
<script>
var lat=" + latStr + @", lon=" + lonStr + @", zoom=" + _zoom + @";
var myLat=lat, myLon=lon, routePts=[];
var tileTpl='" + tileUrl + @"', trafficTpl='" + trafficUrl + @"';
var routeCol='" + routeHex + @"', dotStroke='" + dotStroke + @"';
var tilesDiv=document.getElementById('tiles'), trafDiv=document.getElementById('traffic'), cvs=document.getElementById('overlay');
var ctx=cvs.getContext('2d'), dragging=false, lastX=0, lastY=0;

function lon2x(lo,z){return (lo+180)/360*Math.pow(2,z);}
function lat2y(la,z){var r=la*Math.PI/180;return (1-Math.log(Math.tan(r)+1/Math.cos(r))/Math.PI)/2*Math.pow(2,z);}
function x2lon(x,z){return x/Math.pow(2,z)*360-180;}
function y2lat(y,z){var n=Math.PI-2*Math.PI*y/Math.pow(2,z);return 180/Math.PI*Math.atan(0.5*(Math.exp(n)-Math.exp(-n)));}

function render(){
  var w=window.innerWidth, h=window.innerHeight;
  cvs.width=w; cvs.height=h;
  var cx=lon2x(lon,zoom)*256, cy=lat2y(lat,zoom)*256;
  var ox=cx-w/2, oy=cy-h/2;
  var x0=Math.floor(ox/256), y0=Math.floor(oy/256);
  var x1=Math.floor((ox+w)/256), y1=Math.floor((oy+h)/256);
  var maxT=Math.pow(2,zoom);
  var html='', thtml='';
  for(var x=x0;x<=x1;x++){
    for(var y=y0;y<=y1;y++){
      if(y<0||y>=maxT) continue;
      var wx=((x%maxT)+maxT)%maxT;
      var left=Math.round(x*256-ox), top=Math.round(y*256-oy);
      var u=tileTpl.replace('{z}',zoom).replace('{x}',wx).replace('{y}',y);
      html+=""<img class='t' style='left:""+left+""px;top:""+top+""px' src='""+u+""'/>"";
      if(trafficTpl){
        var tu=trafficTpl.replace('{z}',zoom).replace('{x}',wx).replace('{y}',y);
        thtml+=""<img class='t' style='left:""+left+""px;top:""+top+""px' src='""+tu+""'/>"";
      }
    }
  }
  tilesDiv.innerHTML=html;
  trafDiv.innerHTML=thtml;
  ctx.clearRect(0,0,w,h);
  if(routePts.length>=2){
    ctx.beginPath();
    for(var i=0;i<routePts.length;i++){
      var px=lon2x(routePts[i][1],zoom)*256-ox, py=lat2y(routePts[i][0],zoom)*256-oy;
      if(i===0) ctx.moveTo(px,py); else ctx.lineTo(px,py);
    }
    ctx.strokeStyle=routeCol; ctx.lineWidth=6; ctx.lineCap='round'; ctx.lineJoin='round'; ctx.stroke();
  }
  var mx=lon2x(myLon,zoom)*256-ox, my=lat2y(myLat,zoom)*256-oy;
  ctx.beginPath(); ctx.arc(mx,my,8,0,Math.PI*2); ctx.fillStyle=routeCol; ctx.fill();
  ctx.lineWidth=3; ctx.strokeStyle=dotStroke; ctx.stroke();
}

function setCenter(la,lo,z){ lat=parseFloat(la); lon=parseFloat(lo); if(z) zoom=parseInt(z); render(); }
function setMyPos(la,lo,follow){ myLat=parseFloat(la); myLon=parseFloat(lo); if(follow==='1'){lat=myLat;lon=myLon;} render(); }
function setZoomDelta(d){ zoom=Math.max(3,Math.min(18,zoom+parseInt(d))); render(); }
function setRoute(jsonStr){ try{routePts=JSON.parse(jsonStr);}catch(e){routePts=[];} render(); }

document.addEventListener('pointerdown',function(e){dragging=true;lastX=e.clientX;lastY=e.clientY;});
document.addEventListener('pointermove',function(e){
  if(!dragging) return;
  var dx=e.clientX-lastX, dy=e.clientY-lastY; lastX=e.clientX; lastY=e.clientY;
  var cx=lon2x(lon,zoom)*256-dx, cy=lat2y(lat,zoom)*256-dy;
  lon=x2lon(cx/256,zoom); lat=Math.max(-85,Math.min(85,y2lat(cy/256,zoom)));
  render();
});
document.addEventListener('pointerup',function(){dragging=false;});
window.addEventListener('resize',render);
render();
</script></body></html>";
        }

        private async void SyncMapStateToJs()
        {
            if (!_mapHtmlReady) return;
            try
            {
                await MapWebView.InvokeScriptAsync("setMyPos", new string[] {
                    _curLat.ToString(CultureInfo.InvariantCulture),
                    _curLon.ToString(CultureInfo.InvariantCulture),
                    _navigating ? "1" : "0"
                });
                if (_currentRoute != null && _currentRoute.Points != null && _currentRoute.Points.Count >= 2)
                {
                    var sb = new StringBuilder("[");
                    for (int i = 0; i < _currentRoute.Points.Count; i++)
                    {
                        if (i > 0) sb.Append(",");
                        sb.Append("[").Append(_currentRoute.Points[i].Latitude.ToString(CultureInfo.InvariantCulture))
                          .Append(",").Append(_currentRoute.Points[i].Longitude.ToString(CultureInfo.InvariantCulture)).Append("]");
                    }
                    sb.Append("]");
                    await MapWebView.InvokeScriptAsync("setRoute", new string[] { sb.ToString() });
                }
            }
            catch { }
        }

        private async void ZoomIn_Click(object sender, RoutedEventArgs e)
        {
            _zoom = Math.Min(18, _zoom + 1);
            if (_mapHtmlReady) try { await MapWebView.InvokeScriptAsync("setZoomDelta", new string[] { "1" }); } catch { }
        }

        private async void ZoomOut_Click(object sender, RoutedEventArgs e)
        {
            _zoom = Math.Max(3, _zoom - 1);
            if (_mapHtmlReady) try { await MapWebView.InvokeScriptAsync("setZoomDelta", new string[] { "-1" }); } catch { }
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
                    if (_mapHtmlReady)
                    {
                        await MapWebView.InvokeScriptAsync("setCenter", new string[] {
                            _curLat.ToString(CultureInfo.InvariantCulture),
                            _curLon.ToString(CultureInfo.InvariantCulture), "15"
                        });
                    }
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
            _curLat = coord.Point.Position.Latitude;
            _curLon = coord.Point.Position.Longitude;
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
            SyncMapStateToJs();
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
            _zoom = 15;
            if (_mapHtmlReady)
            {
                try
                {
                    await MapWebView.InvokeScriptAsync("setCenter", new string[] {
                        _curLat.ToString(CultureInfo.InvariantCulture),
                        _curLon.ToString(CultureInfo.InvariantCulture), "15"
                    });
                }
                catch { }
            }
            ShowMapStatus(string.Format("You: {0:0.0000}, {1:0.0000}", _curLat, _curLon));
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
            if (rb != null && rb.Content != null) _travelMode = rb.Content.ToString();
        }

        private void VoiceModeRadio_Checked(object sender, RoutedEventArgs e)
        {
            if (_audio == null) return;
            _voiceModeIdx = (VoiceMutedRadio != null && VoiceMutedRadio.IsChecked == true) ? 2 : ((VoiceChimesRadio != null && VoiceChimesRadio.IsChecked == true) ? 1 : 0);
            _audio.Muted = (_voiceModeIdx == 2);
            _audio.ChimesOnly = (_voiceModeIdx == 1);
            if (QuickMuteBtn != null) QuickMuteBtn.Content = _voiceModeIdx == 0 ? "Voice" : (_voiceModeIdx == 1 ? "Chime" : "Mute");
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

        private void SpeedAlertToggle_Toggled(object sender, RoutedEventArgs e) { _speedAlertEnabled = SpeedAlertToggle.IsOn; }
        private void SpeedLimitSlider_ValueChanged(object sender, Windows.UI.Xaml.Controls.Primitives.RangeBaseValueChangedEventArgs e) { _speedLimitKmh = (int)e.NewValue; }
        private void WifiAutoUpdateToggle_Toggled(object sender, RoutedEventArgs e) { ApplicationData.Current.LocalSettings.Values["WifiAutoUpdate"] = WifiAutoUpdateToggle.IsOn; }

        private async void SearchBox_KeyDown(object sender, KeyRoutedEventArgs e) { if (e.Key == Windows.System.VirtualKey.Enter) await RunSearchAsync(); }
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
                if (!string.IsNullOrWhiteSpace(result.Text)) { SearchBox.Text = result.Text; await RunSearchAsync(); }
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
                SyncMapStateToJs();
                double km = _currentRoute.TotalDistanceMeters / 1000.0;
                int mins = Math.Max(1, (int)Math.Round(_currentRoute.TotalDurationSeconds / 60.0));
                RouteMetaText.Text = string.Format("{0} min · {1:0.1} {2} · {3}", mins, _useMiles ? km * 0.621371 : km, _useMiles ? "mi" : "km", _currentRoute.SourceLabel);
            }
            else RouteMetaText.Text = "Couldn't find a route right now. Check your connection.";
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
            _audio.PlayChime("mb_pack_done.wav");
            ShowMapStatus("Saved " + _selectedPlace.Name);
        }

        private async void ClearRoute_Click(object sender, RoutedEventArgs e)
        {
            _navigating = false;
            _currentRoute = null;
            RouteCard.Visibility = Visibility.Collapsed;
            NavTopBanner.Visibility = Visibility.Collapsed;
            SearchBarPanel.Visibility = Visibility.Visible;
            if (_mapHtmlReady) try { await MapWebView.InvokeScriptAsync("setRoute", new string[] { "[]" }); } catch { }
        }

        private void EnterOled_Click(object sender, RoutedEventArgs e)
        {
            OledOverlay.Visibility = Visibility.Visible;
            BottomNavBar.Visibility = Visibility.Collapsed;
            _audio.PlayChime("mb_oled_toggle.wav");
            if (_displayRequest == null) { _displayRequest = new DisplayRequest(); _displayRequest.RequestActive(); }
        }

        private void ExitOled_Click(object sender, RoutedEventArgs e)
        {
            OledOverlay.Visibility = Visibility.Collapsed;
            BottomNavBar.Visibility = Visibility.Visible;
            if (_displayRequest != null) { _displayRequest.RequestRelease(); _displayRequest = null; }
        }

        private void TabMap_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Visible; OfflineTab.Visibility = Visibility.Collapsed; SavedTab.Visibility = Visibility.Collapsed; SettingsTab.Visibility = Visibility.Collapsed;
        }

        private async void TabOffline_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Collapsed; OfflineTab.Visibility = Visibility.Visible; SavedTab.Visibility = Visibility.Collapsed; SettingsTab.Visibility = Visibility.Collapsed;
            if (_allIndiaPacks.Count == 0)
            {
                OfflineStatusText.Text = "Getting the catalogue ready — just a moment";
                _allIndiaPacks = await _net.FetchOfflineCatalogueAsync();
                OfflineStatusText.Text = _allIndiaPacks.Any(p => p.IsDownloaded) ? "Your saved maps are ready offline." : "Nothing downloaded yet. Pick a region and we'll keep it ready offline.";
            }
            ShowOfflineLevel(0);
        }

        private void TabSaved_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Collapsed; OfflineTab.Visibility = Visibility.Collapsed; SavedTab.Visibility = Visibility.Visible; SettingsTab.Visibility = Visibility.Collapsed;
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

        private void TabSettings_Click(object sender, RoutedEventArgs e)
        {
            MapTab.Visibility = Visibility.Collapsed; OfflineTab.Visibility = Visibility.Collapsed; SavedTab.Visibility = Visibility.Collapsed; SettingsTab.Visibility = Visibility.Visible;
        }

        private void OfflineBrowseWorld_Click(object sender, RoutedEventArgs e) { ShowOfflineLevel(1); }
        private void OfflineBack_Click(object sender, RoutedEventArgs e) { if (_offlineLevel > 0) ShowOfflineLevel(_offlineLevel - 1); }

        private void ShowOfflineLevel(int lvl)
        {
            _offlineLevel = lvl;
            OfflineBackBtn.Visibility = lvl == 0 ? Visibility.Collapsed : Visibility.Visible;
            if (lvl == 0) { OfflineHeaderText.Text = "Offline maps"; OfflineListView.ItemsSource = _allIndiaPacks.Where(p => p.IsDownloaded).ToList(); }
            else if (lvl == 1)
            {
                OfflineHeaderText.Text = "World";
                OfflineListView.ItemsSource = _worldCatalog.Keys.Select(c => new OfflineRegionItem { DisplayName = c, IsFolder = true, FolderSubtitle = _worldCatalog[c].Count + " countries ›" }).ToList();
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
                OfflineListView.ItemsSource = _selectedCountry == "India" ? _allIndiaPacks : new List<OfflineRegionItem> { new OfflineRegionItem { DisplayName = _selectedCountry, IsFolder = true, FolderSubtitle = "Packs will appear here automatically once published." } };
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
                bool ok = await _net.DownloadOfflinePackAsync(sel, async (pct, doneBytes, totalBytes) =>
                {
                    await Dispatcher.RunAsync(CoreDispatcherPriority.Normal, () =>
                    {
                        DownloadProgressBar.Value = pct;
                        DownloadProgressText.Text = string.Format("{0}: {1:0}% ({2:0.1} / {3:0.1} MB)", sel.DisplayName, pct, doneBytes / 1048576.0, totalBytes / 1048576.0);
                    });
                });
                _isDownloading = false;
                DownloadProgressPanel.Visibility = Visibility.Collapsed;
                OfflineStatusText.Text = ok ? ("All set. " + sel.DisplayName + " is ready offline.") : ("Couldn't finish " + sel.DisplayName + " right now.");
                if (ok) _audio.PlayChime("mb_pack_done.wav");
                ShowOfflineLevel(_offlineLevel);
            }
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
    }
}
