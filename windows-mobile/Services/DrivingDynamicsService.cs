using System;
using System.Collections.Generic;
using System.Globalization;
using Windows.Data.Json;
using Windows.Storage;

namespace MonoBeamW10M.Services
{
    public class WorldLanguageItem
    {
        public string Code { get; set; }
        public string NativeLabel { get; set; }
        public string EnglishName { get; set; }
        public string DisplayLabel { get { return NativeLabel + " (" + EnglishName + ")"; } }
    }

    public static class DrivingDynamicsService
    {
        public static readonly List<WorldLanguageItem> WorldLanguages = new List<WorldLanguageItem>
        {
            new WorldLanguageItem { Code = "en", NativeLabel = "English", EnglishName = "English" },
            new WorldLanguageItem { Code = "hi", NativeLabel = "हिन्दी", EnglishName = "Hindi" },
            new WorldLanguageItem { Code = "mr", NativeLabel = "मराठी", EnglishName = "Marathi" },
            new WorldLanguageItem { Code = "ta", NativeLabel = "தமிழ்", EnglishName = "Tamil" },
            new WorldLanguageItem { Code = "te", NativeLabel = "తెలుగు", EnglishName = "Telugu" },
            new WorldLanguageItem { Code = "kn", NativeLabel = "ಕನ್ನಡ", EnglishName = "Kannada" },
            new WorldLanguageItem { Code = "ml", NativeLabel = "മലയാളം", EnglishName = "Malayalam" },
            new WorldLanguageItem { Code = "gu", NativeLabel = "ગુજરાતી", EnglishName = "Gujarati" },
            new WorldLanguageItem { Code = "bn", NativeLabel = "বাংলা", EnglishName = "Bengali" },
            new WorldLanguageItem { Code = "pa", NativeLabel = "ਪੰਜਾਬੀ", EnglishName = "Punjabi" },
            new WorldLanguageItem { Code = "ur", NativeLabel = "اردو", EnglishName = "Urdu" },
            new WorldLanguageItem { Code = "or", NativeLabel = "ଓଡ଼ିଆ", EnglishName = "Odia" },
            new WorldLanguageItem { Code = "as", NativeLabel = "অসমীয়া", EnglishName = "Assamese" },
            new WorldLanguageItem { Code = "es", NativeLabel = "Español", EnglishName = "Spanish" },
            new WorldLanguageItem { Code = "fr", NativeLabel = "Français", EnglishName = "French" },
            new WorldLanguageItem { Code = "de", NativeLabel = "Deutsch", EnglishName = "German" },
            new WorldLanguageItem { Code = "pt", NativeLabel = "Português", EnglishName = "Portuguese" },
            new WorldLanguageItem { Code = "it", NativeLabel = "Italiano", EnglishName = "Italian" },
            new WorldLanguageItem { Code = "nl", NativeLabel = "Nederlands", EnglishName = "Dutch" },
            new WorldLanguageItem { Code = "ru", NativeLabel = "Русский", EnglishName = "Russian" },
            new WorldLanguageItem { Code = "ar", NativeLabel = "العربية", EnglishName = "Arabic" },
            new WorldLanguageItem { Code = "zh", NativeLabel = "中文", EnglishName = "Chinese" },
            new WorldLanguageItem { Code = "ja", NativeLabel = "日本語", EnglishName = "Japanese" },
            new WorldLanguageItem { Code = "ko", NativeLabel = "한국어", EnglishName = "Korean" },
            new WorldLanguageItem { Code = "tr", NativeLabel = "Türkçe", EnglishName = "Turkish" },
            new WorldLanguageItem { Code = "id", NativeLabel = "Bahasa Indonesia", EnglishName = "Indonesian" },
            new WorldLanguageItem { Code = "th", NativeLabel = "ไทย", EnglishName = "Thai" },
            new WorldLanguageItem { Code = "vi", NativeLabel = "Tiếng Việt", EnglishName = "Vietnamese" },
            new WorldLanguageItem { Code = "pl", NativeLabel = "Polski", EnglishName = "Polish" },
            new WorldLanguageItem { Code = "sv", NativeLabel = "Svenska", EnglishName = "Swedish" }
        };

        public static double CarDayHwy = 1.0;
        public static double CarDayCity = 1.0;
        public static double CarNightHwy = 0.90;
        public static double CarNightCity = 0.92;
        public static double BikeDayHwy = 0.96;
        public static double BikeDayCity = 1.08;
        public static double BikeNightHwy = 0.86;
        public static double BikeNightCity = 0.96;
        public static double StopRatio = 0.12;
        public static long TotalElevationGainM = 0;
        public static double AvgEtaErrorMin = 0.0;
        public static int CompletedTrips = 0;
        public static int SamplesCount = 0;

        private static double _smoothedMovingSpeedMps = 0.0;
        private static long _lastSampleMs = 0;
        private static double? _lastAltMeters = null;
        private static double _recentClimbRateMPerKm = 0.0;
        private static double _tripPredictedSec = 0.0;
        private static double _tripElevationGainM = 0.0;
        private static bool _loaded = false;

        private static double Clamp(double v, double lo, double hi)
        {
            if (v < lo) return lo;
            if (v > hi) return hi;
            return v;
        }

        public static string SelectedLanguageCode
        {
            get
            {
                try
                {
                    var vals = ApplicationData.Current.LocalSettings.Values;
                    if (vals.ContainsKey("AppLanguage"))
                    {
                        string s = vals["AppLanguage"] as string;
                        if (!string.IsNullOrWhiteSpace(s)) return s.Trim().ToLowerInvariant();
                    }
                }
                catch { }
                return "en";
            }
            set
            {
                try
                {
                    ApplicationData.Current.LocalSettings.Values["AppLanguage"] = string.IsNullOrWhiteSpace(value) ? "en" : value.Trim().ToLowerInvariant();
                }
                catch { }
            }
        }

        public static string ToTomTomLanguage(string code)
        {
            string c = (code ?? "en").Trim().ToLowerInvariant();
            switch (c)
            {
                case "hi": return "hi-IN";
                case "mr": return "mr-IN";
                case "ta": return "ta-IN";
                case "te": return "te-IN";
                case "kn": return "kn-IN";
                case "ml": return "ml-IN";
                case "gu": return "gu-IN";
                case "bn": return "bn-IN";
                case "pa": return "pa-IN";
                case "ur": return "ur-PK";
                case "es": return "es-ES";
                case "fr": return "fr-FR";
                case "de": return "de-DE";
                case "pt": return "pt-BR";
                case "it": return "it-IT";
                case "nl": return "nl-NL";
                case "ru": return "ru-RU";
                case "ar": return "ar";
                case "zh": return "zh-CN";
                case "ja": return "ja-JP";
                case "ko": return "ko-KR";
                case "tr": return "tr-TR";
                case "id": return "id-ID";
                case "th": return "th-TH";
                case "vi": return "vi-VN";
                case "pl": return "pl-PL";
                case "sv": return "sv-SE";
                default: return "en-GB";
            }
        }

        public static void EnsureLoaded()
        {
            if (_loaded) return;
            _loaded = true;
            try
            {
                var v = ApplicationData.Current.LocalSettings.Values;
                CarDayHwy = GetDouble(v, "dyn_car_day_hwy", 1.0);
                CarDayCity = GetDouble(v, "dyn_car_day_city", 1.0);
                CarNightHwy = GetDouble(v, "dyn_car_night_hwy", 0.90);
                CarNightCity = GetDouble(v, "dyn_car_night_city", 0.92);
                BikeDayHwy = GetDouble(v, "dyn_bike_day_hwy", 0.96);
                BikeDayCity = GetDouble(v, "dyn_bike_day_city", 1.08);
                BikeNightHwy = GetDouble(v, "dyn_bike_night_hwy", 0.86);
                BikeNightCity = GetDouble(v, "dyn_bike_night_city", 0.96);
                StopRatio = GetDouble(v, "dyn_stop_ratio", 0.12);
                TotalElevationGainM = GetLong(v, "dyn_elev_gain_m", 0);
                AvgEtaErrorMin = GetDouble(v, "dyn_avg_eta_err", 0.0);
                CompletedTrips = GetInt(v, "dyn_trips", 0);
                SamplesCount = GetInt(v, "dyn_samples", 0);
            }
            catch { }
        }

        private static double GetDouble(Windows.Foundation.Collections.IPropertySet v, string k, double def)
        {
            if (v.ContainsKey(k) && v[k] is double) return (double)v[k];
            return def;
        }
        private static int GetInt(Windows.Foundation.Collections.IPropertySet v, string k, int def)
        {
            if (v.ContainsKey(k) && v[k] is int) return (int)v[k];
            return def;
        }
        private static long GetLong(Windows.Foundation.Collections.IPropertySet v, string k, long def)
        {
            if (v.ContainsKey(k) && v[k] is long) return (long)v[k];
            return def;
        }

        public static void Save()
        {
            try
            {
                var v = ApplicationData.Current.LocalSettings.Values;
                v["dyn_car_day_hwy"] = CarDayHwy;
                v["dyn_car_day_city"] = CarDayCity;
                v["dyn_car_night_hwy"] = CarNightHwy;
                v["dyn_car_night_city"] = CarNightCity;
                v["dyn_bike_day_hwy"] = BikeDayHwy;
                v["dyn_bike_day_city"] = BikeDayCity;
                v["dyn_bike_night_hwy"] = BikeNightHwy;
                v["dyn_bike_night_city"] = BikeNightCity;
                v["dyn_stop_ratio"] = StopRatio;
                v["dyn_elev_gain_m"] = TotalElevationGainM;
                v["dyn_avg_eta_err"] = AvgEtaErrorMin;
                v["dyn_trips"] = CompletedTrips;
                v["dyn_samples"] = SamplesCount;
            }
            catch { }
        }

        public static bool IsNightNow()
        {
            var now = DateTime.Now;
            int mins = now.Hour * 60 + now.Minute;
            return mins >= (19 * 60 + 30) || mins < (6 * 60);
        }

        public static bool IsPeakHourNow()
        {
            int hr = DateTime.Now.Hour;
            return (hr >= 8 && hr <= 11) || (hr >= 17 && hr <= 21);
        }

        public static void StartTripTelemetry(double predictedSeconds, double? initialAltMeters)
        {
            EnsureLoaded();
            _smoothedMovingSpeedMps = 0.0;
            _lastSampleMs = 0;
            _lastAltMeters = initialAltMeters;
            _recentClimbRateMPerKm = 0.0;
            _tripPredictedSec = Math.Max(60.0, predictedSeconds);
            _tripElevationGainM = 0.0;
        }

        public static double CalibrateRouteDurationSeconds(
            double rawDistanceMeters,
            double rawDurationSeconds,
            string mode,
            int stepCount,
            bool hasLiveTraffic)
        {
            EnsureLoaded();
            if (rawDistanceMeters <= 10.0) return Math.Max(30.0, rawDurationSeconds);
            string m = (mode ?? "Drive").ToLowerInvariant();
            if (m.Contains("walk") || m.Contains("foot")) return Math.Max(30.0, rawDistanceMeters / 1.35);

            bool isBike = m.Contains("motor") || m.Contains("bike");
            bool night = IsNightNow();
            bool peak = IsPeakHourNow();
            double rawAvgKmh = (rawDistanceMeters / Math.Max(1.0, rawDurationSeconds)) * 3.6;
            bool isHighway = rawDistanceMeters >= 18000.0 || rawAvgKmh >= 52.0;

            double practicalKmh = isBike
                ? (isHighway ? 58.0 : (rawAvgKmh >= 34.0 ? 39.0 : 28.0))
                : (isHighway ? 72.0 : (rawAvgKmh >= 34.0 ? 36.0 : 24.0));

            double baseSec;
            if (hasLiveTraffic)
            {
                baseSec = rawDurationSeconds;
            }
            else
            {
                double practicalSec = (rawDistanceMeters / 1000.0) / practicalKmh * 3600.0;
                double blended = rawDurationSeconds * 0.40 + practicalSec * 0.60;
                double trafficMult = (peak && !isHighway) ? (isBike ? 1.14 : 1.24)
                    : (peak && isHighway ? 1.07 : (night ? 0.94 : 1.04));
                baseSec = blended * trafficMult;
            }

            double paceFactor;
            if (isBike)
                paceFactor = night ? (isHighway ? BikeNightHwy : BikeNightCity) : (isHighway ? BikeDayHwy : BikeDayCity);
            else
                paceFactor = night ? (isHighway ? CarNightHwy : CarNightCity) : (isHighway ? CarDayHwy : CarDayCity);
            paceFactor = Clamp(paceFactor, 0.65, 1.45);

            double turnBufferSec = Math.Min(45, Math.Max(0, stepCount)) * (isBike ? 5.0 : 8.0);
            double transitionBufferSec = rawDistanceMeters >= 12000.0 ? 90.0 : 0.0;
            double stopAdj = hasLiveTraffic ? 1.0 : (1.0 + Clamp(StopRatio - 0.12, -0.08, 0.25) * 0.55);

            return Math.Max(45.0, (baseSec / paceFactor) * stopAdj + turnBufferSec + transitionBufferSec);
        }

        public static double RecordLiveSampleAndComputeRemainingSeconds(
            double remainingDistanceMeters,
            double baseRouteSpeedMps,
            double currentSpeedMps,
            double? currentAltMeters,
            string mode)
        {
            EnsureLoaded();
            string m = (mode ?? "Drive").ToLowerInvariant();
            bool isWalk = m.Contains("walk") || m.Contains("foot");
            bool isBike = m.Contains("motor") || m.Contains("bike");
            double safeBase = Clamp(baseRouteSpeedMps, 1.5, 32.0);
            double spd = Clamp(currentSpeedMps, 0.0, 48.0);

            long nowMs = (long)(DateTime.UtcNow - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalMilliseconds;
            double dtSec = _lastSampleMs > 0 ? Clamp((nowMs - _lastSampleMs) / 1000.0, 0.5, 30.0) : 0.0;
            _lastSampleMs = nowMs;

            if (!isWalk && dtSec >= 0.8)
            {
                bool isStopped = spd < (5.0 / 3.6);
                StopRatio = Clamp(StopRatio * 0.985 + (isStopped ? 1.0 : 0.0) * 0.015, 0.02, 0.45);

                if (currentAltMeters.HasValue)
                {
                    if (_lastAltMeters.HasValue)
                    {
                        double dAlt = currentAltMeters.Value - _lastAltMeters.Value;
                        if (dAlt >= 1.5 && dAlt <= 60.0)
                        {
                            _tripElevationGainM += dAlt;
                            double movedKm = Math.Max(0.02, spd * dtSec / 1000.0);
                            double grade = Clamp(dAlt / movedKm, 0.0, 140.0);
                            _recentClimbRateMPerKm = _recentClimbRateMPerKm * 0.75 + grade * 0.25;
                        }
                        else if (dAlt < -1.0)
                        {
                            _recentClimbRateMPerKm *= 0.80;
                        }
                    }
                    _lastAltMeters = currentAltMeters.Value;
                }

                if (!isStopped && spd >= 2.8)
                {
                    _smoothedMovingSpeedMps = _smoothedMovingSpeedMps <= 0.1 ? spd : (_smoothedMovingSpeedMps * 0.82 + spd * 0.18);
                    double ratio = Clamp(spd / safeBase, 0.60, 1.50);
                    bool night = IsNightNow();
                    bool isHwy = spd >= (52.0 / 3.6);
                    double a = 0.018;
                    if (isBike)
                    {
                        if (night && isHwy) BikeNightHwy = Clamp(BikeNightHwy * (1 - a) + ratio * a, 0.65, 1.45);
                        else if (night) BikeNightCity = Clamp(BikeNightCity * (1 - a) + ratio * a, 0.65, 1.45);
                        else if (isHwy) BikeDayHwy = Clamp(BikeDayHwy * (1 - a) + ratio * a, 0.65, 1.45);
                        else BikeDayCity = Clamp(BikeDayCity * (1 - a) + ratio * a, 0.65, 1.45);
                    }
                    else
                    {
                        if (night && isHwy) CarNightHwy = Clamp(CarNightHwy * (1 - a) + ratio * a, 0.65, 1.45);
                        else if (night) CarNightCity = Clamp(CarNightCity * (1 - a) + ratio * a, 0.65, 1.45);
                        else if (isHwy) CarDayHwy = Clamp(CarDayHwy * (1 - a) + ratio * a, 0.65, 1.45);
                        else CarDayCity = Clamp(CarDayCity * (1 - a) + ratio * a, 0.65, 1.45);
                    }
                }
                SamplesCount++;
                if (SamplesCount % 5 == 0) Save();
            }

            double liveBlend = safeBase;
            if (_smoothedMovingSpeedMps >= 2.5)
            {
                double w = remainingDistanceMeters <= 3000.0 ? 0.70 : (remainingDistanceMeters <= 15000.0 ? 0.55 : 0.35);
                liveBlend = Clamp(_smoothedMovingSpeedMps * w + safeBase * (1.0 - w), 1.5, 38.0);
            }
            double ghatPenalty = _recentClimbRateMPerKm >= 25.0
                ? Clamp(1.0 + ((_recentClimbRateMPerKm - 20.0) / 180.0), 1.0, 1.38)
                : 1.0;

            return Math.Max(15.0, (remainingDistanceMeters / liveBlend) * ghatPenalty);
        }

        public static void ComputeTurnWarnDistancesMeters(double currentSpeedMps, string mode, out double earlyWarnM, out double actionWarnM)
        {
            string m = (mode ?? "Drive").ToLowerInvariant();
            if (m.Contains("walk") || m.Contains("foot"))
            {
                earlyWarnM = 120.0;
                actionWarnM = 35.0;
                return;
            }
            double spd = Clamp(currentSpeedMps > 1.0 ? currentSpeedMps : 11.0, 4.0, 36.0);
            earlyWarnM = Clamp(spd * 24.0, 180.0, 900.0);
            actionWarnM = Clamp(spd * 7.5, 55.0, 260.0);
        }

        public static void FinishTripTelemetry(double actualDurationSeconds)
        {
            EnsureLoaded();
            if (actualDurationSeconds < 90.0) return;
            double errMin = _tripPredictedSec > 60.0 ? Math.Abs(actualDurationSeconds - _tripPredictedSec) / 60.0 : 0.0;
            AvgEtaErrorMin = CompletedTrips == 0 ? errMin : (AvgEtaErrorMin * 0.75 + errMin * 0.25);
            TotalElevationGainM += (long)Math.Round(_tripElevationGainM);
            CompletedTrips++;
            _tripElevationGainM = 0.0;
            _tripPredictedSec = 0.0;
            Save();
        }

        public static string ExportSyncJsonString()
        {
            EnsureLoaded();
            long ts = (long)(DateTime.UtcNow - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalMilliseconds;
            var o = new JsonObject();
            o["action"] = JsonValue.CreateStringValue("dynamics");
            o["source"] = JsonValue.CreateStringValue("Windows 10 Mobile");
            o["sessionId"] = JsonValue.CreateStringValue("dyn_" + (ts / 1000L).ToString(CultureInfo.InvariantCulture));
            o["ts"] = JsonValue.CreateNumberValue(ts);
            o["carDayHwy"] = JsonValue.CreateNumberValue(CarDayHwy);
            o["carDayCity"] = JsonValue.CreateNumberValue(CarDayCity);
            o["carNightHwy"] = JsonValue.CreateNumberValue(CarNightHwy);
            o["carNightCity"] = JsonValue.CreateNumberValue(CarNightCity);
            o["bikeDayHwy"] = JsonValue.CreateNumberValue(BikeDayHwy);
            o["bikeDayCity"] = JsonValue.CreateNumberValue(BikeDayCity);
            o["bikeNightHwy"] = JsonValue.CreateNumberValue(BikeNightHwy);
            o["bikeNightCity"] = JsonValue.CreateNumberValue(BikeNightCity);
            o["stopRatio"] = JsonValue.CreateNumberValue(StopRatio);
            o["totalElevationGainM"] = JsonValue.CreateNumberValue(TotalElevationGainM);
            o["avgEtaErrorMin"] = JsonValue.CreateNumberValue(AvgEtaErrorMin);
            o["completedTrips"] = JsonValue.CreateNumberValue(CompletedTrips);
            o["samplesCount"] = JsonValue.CreateNumberValue(SamplesCount);
            return o.Stringify();
        }

        public static void MergeSyncJson(JsonObject obj)
        {
            EnsureLoaded();
            int remoteSamples = (int)obj.GetNamedNumber("samplesCount", 0);
            if (remoteSamples <= 0) return;
            double w = Clamp((double)remoteSamples / Math.Max(1, SamplesCount + remoteSamples), 0.25, 0.75);
            CarDayHwy = Clamp(CarDayHwy * (1 - w) + obj.GetNamedNumber("carDayHwy", CarDayHwy) * w, 0.65, 1.45);
            CarDayCity = Clamp(CarDayCity * (1 - w) + obj.GetNamedNumber("carDayCity", CarDayCity) * w, 0.65, 1.45);
            CarNightHwy = Clamp(CarNightHwy * (1 - w) + obj.GetNamedNumber("carNightHwy", CarNightHwy) * w, 0.65, 1.45);
            CarNightCity = Clamp(CarNightCity * (1 - w) + obj.GetNamedNumber("carNightCity", CarNightCity) * w, 0.65, 1.45);
            BikeDayHwy = Clamp(BikeDayHwy * (1 - w) + obj.GetNamedNumber("bikeDayHwy", BikeDayHwy) * w, 0.65, 1.45);
            BikeDayCity = Clamp(BikeDayCity * (1 - w) + obj.GetNamedNumber("bikeDayCity", BikeDayCity) * w, 0.65, 1.45);
            BikeNightHwy = Clamp(BikeNightHwy * (1 - w) + obj.GetNamedNumber("bikeNightHwy", BikeNightHwy) * w, 0.65, 1.45);
            BikeNightCity = Clamp(BikeNightCity * (1 - w) + obj.GetNamedNumber("bikeNightCity", BikeNightCity) * w, 0.65, 1.45);
            StopRatio = Clamp(StopRatio * (1 - w) + obj.GetNamedNumber("stopRatio", StopRatio) * w, 0.02, 0.45);
            TotalElevationGainM = Math.Max(TotalElevationGainM, (long)obj.GetNamedNumber("totalElevationGainM", TotalElevationGainM));
            CompletedTrips = Math.Max(CompletedTrips, (int)obj.GetNamedNumber("completedTrips", CompletedTrips));
            SamplesCount = Math.Max(SamplesCount, remoteSamples);
            Save();
        }

        public static void Reset()
        {
            CarDayHwy = 1.0; CarDayCity = 1.0; CarNightHwy = 0.90; CarNightCity = 0.92;
            BikeDayHwy = 0.96; BikeDayCity = 1.08; BikeNightHwy = 0.86; BikeNightCity = 0.96;
            StopRatio = 0.12; TotalElevationGainM = 0; AvgEtaErrorMin = 0.0;
            CompletedTrips = 0; SamplesCount = 0;
            _smoothedMovingSpeedMps = 0.0; _lastAltMeters = null; _recentClimbRateMPerKm = 0.0;
            Save();
        }

        public static string BuildSummaryText()
        {
            EnsureLoaded();
            double carDay = (CarDayHwy + CarDayCity) / 2.0;
            double carNight = (CarNightHwy + CarNightCity) / 2.0;
            double bikeDay = (BikeDayHwy + BikeDayCity) / 2.0;
            double bikeNight = (BikeNightHwy + BikeNightCity) / 2.0;
            int stopPct = (int)Math.Round(StopRatio * 100.0);
            string status = SamplesCount < 15
                ? string.Format(CultureInfo.InvariantCulture, "calibrating ({0} pts)", SamplesCount)
                : string.Format(CultureInfo.InvariantCulture, "learned ({0} trips)", CompletedTrips);
            return string.Format(
                CultureInfo.InvariantCulture,
                "Status: {0}\nCar pace: day {1:0.00}x · night {2:0.00}x\nBike pace: day {3:0.00}x · night {4:0.00}x\nStop pressure: {5}% · Climbed ▲ {6} m",
                status, carDay, carNight, bikeDay, bikeNight, stopPct, TotalElevationGainM);
        }
    }
}
