using System;
using Windows.Data.Xml.Dom;
using Windows.UI.Notifications;

namespace MonoBeamW10M.Services
{
    public static class LiveTileService
    {
        private static string Esc(string s)
        {
            if (string.IsNullOrEmpty(s)) return "";
            return s.Replace("&", "&amp;").Replace("<", "&lt;").Replace(">", "&gt;").Replace("\"", "&quot;").Replace("'", "&apos;");
        }

        public static void UpdateLiveTile(
            bool navigating,
            string destination,
            string nextTurn,
            string etaText,
            string distText,
            string modeLabel,
            int offlineDistrictCount,
            string offlineSummary,
            string speedText)
        {
            try
            {
                string title = navigating
                    ? (string.IsNullOrWhiteSpace(destination) ? "Navigating" : destination)
                    : "MonoBeam";
                string turnLine = navigating
                    ? (string.IsNullOrWhiteSpace(nextTurn) ? "Continue on route" : nextTurn)
                    : (offlineDistrictCount > 0 ? (offlineDistrictCount + " district(s) offline") : "Ready to navigate");
                string etaLine = navigating
                    ? (etaText + " · " + distText)
                    : (modeLabel + " · Ready");
                string smallBadge = navigating ? "NAV" : (offlineDistrictCount > 0 ? (offlineDistrictCount + " MAP") : "GO");
                string detailOffline = string.IsNullOrWhiteSpace(offlineSummary)
                    ? "Offline maps: none downloaded"
                    : ("Offline: " + offlineSummary);

                // Classic Windows 10 Mobile transparent Live Tile with "peek" flip animation:
                // Smoothly alternates between the transparent MonoBeam icon and live navigation/status info!
                string xml =
                    "<tile>" +
                    "  <visual branding=\"name\">" +
                    "    <binding template=\"TileSmall\" hint-textStacking=\"center\">" +
                    "      <image placement=\"peek\" src=\"Assets/Square150x150Logo.png\" />" +
                    "      <text hint-style=\"subtitle\" hint-align=\"center\">" + Esc(smallBadge) + "</text>" +
                    "      <text hint-style=\"captionSubtle\" hint-align=\"center\">" + Esc(speedText) + "</text>" +
                    "    </binding>" +
                    "    <binding template=\"TileMedium\" branding=\"name\">" +
                    "      <image placement=\"peek\" src=\"Assets/Square150x150Logo.png\" />" +
                    "      <text hint-style=\"base\" hint-wrap=\"true\">" + Esc(title) + "</text>" +
                    "      <text hint-style=\"captionSubtle\" hint-wrap=\"true\">" + Esc(turnLine) + "</text>" +
                    "      <text hint-style=\"captionSubtle\">" + Esc(etaLine) + "</text>" +
                    "    </binding>" +
                    "    <binding template=\"TileWide\" branding=\"name\" hint-lockDetailedStatus1=\"" + Esc(title + " · " + etaLine) + "\" hint-lockDetailedStatus2=\"" + Esc(turnLine) + "\" hint-lockDetailedStatus3=\"" + Esc(navigating ? ("Speed: " + speedText + " · MonoBeam") : detailOffline) + "\">" +
                    "      <image placement=\"peek\" src=\"Assets/Wide310x150Logo.png\" />" +
                    "      <text hint-style=\"subtitle\" hint-wrap=\"false\">" + Esc(title) + "</text>" +
                    "      <text hint-style=\"body\" hint-wrap=\"true\">" + Esc(turnLine) + "</text>" +
                    "      <text hint-style=\"captionSubtle\">" + Esc(etaLine) + " · " + Esc(speedText) + "</text>" +
                    "      <text hint-style=\"captionSubtle\">" + Esc(detailOffline) + "</text>" +
                    "    </binding>" +
                    "    <binding template=\"TileLarge\" branding=\"name\">" +
                    "      <image placement=\"peek\" src=\"Assets/Square310x310Logo.png\" />" +
                    "      <text hint-style=\"title\" hint-wrap=\"true\">" + Esc(title) + "</text>" +
                    "      <text hint-style=\"subtitle\" hint-wrap=\"true\">" + Esc(turnLine) + "</text>" +
                    "      <text hint-style=\"body\">" + Esc(etaLine) + "</text>" +
                    "      <text hint-style=\"captionSubtle\">Speed: " + Esc(speedText) + " · Mode: " + Esc(modeLabel) + "</text>" +
                    "      <text hint-style=\"captionSubtle\" hint-wrap=\"true\">" + Esc(detailOffline) + "</text>" +
                    "    </binding>" +
                    "  </visual>" +
                    "</tile>";

                var doc = new XmlDocument();
                doc.LoadXml(xml);
                var updater = TileUpdateManager.CreateTileUpdaterForApplication();
                updater.EnableNotificationQueue(false);
                updater.Update(new TileNotification(doc));

                // Also update Lock Screen badge so Quick Status & Detailed Status wake cleanly
                var badgeUpdater = BadgeUpdateManager.CreateBadgeUpdaterForApplication();
                if (navigating)
                {
                    var bDoc = new XmlDocument();
                    bDoc.LoadXml("<badge value=\"activity\"/>");
                    badgeUpdater.Update(new BadgeNotification(bDoc));
                }
                else
                {
                    badgeUpdater.Clear();
                }
            }
            catch { }
        }

        public static void UpdateActionCenterNavNotification(
            string destination,
            string nextTurn,
            string etaText,
            string distText,
            bool silentUpdate)
        {
            try
            {
                string line1 = (string.IsNullOrWhiteSpace(destination) ? "Navigating" : destination) + " · " + etaText + " (" + distText + ")";
                string line2 = string.IsNullOrWhiteSpace(nextTurn) ? "Continue on route" : nextTurn;
                string toastXml =
                    "<toast scenario=\"reminder\">" +
                    "  <visual>" +
                    "    <binding template=\"ToastGeneric\">" +
                    "      <text>" + Esc(line1) + "</text>" +
                    "      <text>" + Esc(line2) + "</text>" +
                    "      <text>MonoBeam active navigation</text>" +
                    "    </binding>" +
                    "  </visual>" +
                    "  <actions>" +
                    "    <action content=\"Exit navigation\" arguments=\"action=exit_nav\" activationType=\"foreground\" />" +
                    "  </actions>" +
                    "  <audio silent=\"true\" />" +
                    "</toast>";

                var doc = new XmlDocument();
                doc.LoadXml(toastXml);
                var toast = new ToastNotification(doc)
                {
                    Tag = "monobeam_nav",
                    Group = "nav",
                    SuppressPopup = silentUpdate
                };
                ToastNotificationManager.CreateToastNotifier().Show(toast);
            }
            catch { }
        }

        public static void ClearActionCenterNavNotification()
        {
            try
            {
                ToastNotificationManager.History.Remove("monobeam_nav", "nav");
            }
            catch { }
        }
    }
}
