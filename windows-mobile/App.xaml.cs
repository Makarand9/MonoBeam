using Windows.ApplicationModel.Activation;
using Windows.UI.Xaml;
using Windows.UI.Xaml.Controls;

namespace MonoBeamW10M
{
    sealed partial class App : Application
    {
        public App()
        {
            this.InitializeComponent();
        }

        private void EnsureRootFrame(string arguments)
        {
            Frame rootFrame = Window.Current.Content as Frame;
            if (rootFrame == null)
            {
                rootFrame = new Frame();
                Window.Current.Content = rootFrame;
            }
            if (rootFrame.Content == null)
            {
                rootFrame.Navigate(typeof(MainPage), arguments);
            }
        }

        protected override void OnLaunched(LaunchActivatedEventArgs e)
        {
            EnsureRootFrame(e.Arguments);
            Window.Current.Activate();
        }

        protected override void OnActivated(IActivatedEventArgs args)
        {
            base.OnActivated(args);
            EnsureRootFrame("");
            var toastArgs = args as ToastNotificationActivatedEventArgs;
            if (toastArgs != null && toastArgs.Argument == "action=exit_nav")
            {
                if (MainPage.Current != null)
                {
                    MainPage.Current.EndNavigationFromNotification();
                }
                else
                {
                    MonoBeamW10M.Services.LiveTileService.ClearActionCenterNavNotification();
                }
            }
            Window.Current.Activate();
        }
    }
}
