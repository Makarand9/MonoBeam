using System;
using System.Numerics;
using Windows.UI.Composition;
using Windows.UI.Xaml;
using Windows.UI.Xaml.Hosting;

namespace MonoBeamW10M.Services
{
    /// <summary>
    /// Dedicated GPU Composition-thread visual engine for Windows 10 Mobile (10.0.10586.0+).
    /// Runs tile fade-ins, 3D navigation pitch, pulsing GPS halo, smooth puck rotation,
    /// and HUD card transitions on the DWM/Composition GPU thread without blocking UI/JS/GPS.
    /// </summary>
    public sealed class CompositionGpuEnhancer
    {
        private Compositor _compositor;
        private CubicBezierEasingFunction _easeOut;
        private CubicBezierEasingFunction _easeInOut;
        private bool _haloPulsing = false;
        private bool _navPitchActive = false;
        private float _lastPuckAngle = 0f;
        private bool _hasPuckAngle = false;

        private bool EnsureCompositor(UIElement sampleElement)
        {
            if (_compositor != null) return true;
            if (sampleElement == null) return false;
            try
            {
                Visual v = ElementCompositionPreview.GetElementVisual(sampleElement);
                if (v == null) return false;
                _compositor = v.Compositor;
                _easeOut = _compositor.CreateCubicBezierEasingFunction(
                    new Vector2(0.16f, 1.0f),
                    new Vector2(0.30f, 1.0f));
                _easeInOut = _compositor.CreateCubicBezierEasingFunction(
                    new Vector2(0.42f, 0.0f),
                    new Vector2(0.58f, 1.0f));
                return true;
            }
            catch
            {
                return false;
            }
        }

        public void AnimateTileFadeIn(UIElement tileElement)
        {
            if (tileElement == null) return;
            try
            {
                if (!EnsureCompositor(tileElement)) return;
                Visual visual = ElementCompositionPreview.GetElementVisual(tileElement);
                visual.Opacity = 0f;
                ScalarKeyFrameAnimation fade = _compositor.CreateScalarKeyFrameAnimation();
                fade.InsertKeyFrame(0f, 0f);
                fade.InsertKeyFrame(1f, 1f, _easeOut);
                fade.Duration = TimeSpan.FromMilliseconds(160);
                visual.StartAnimation("Opacity", fade);
            }
            catch { }
        }

        public void AnimateRouteReveal(UIElement casingElement, UIElement lineElement)
        {
            try
            {
                UIElement probe = lineElement ?? casingElement;
                if (!EnsureCompositor(probe)) return;
                if (casingElement != null)
                {
                    Visual vc = ElementCompositionPreview.GetElementVisual(casingElement);
                    ScalarKeyFrameAnimation fc = _compositor.CreateScalarKeyFrameAnimation();
                    fc.InsertKeyFrame(0f, 0.15f);
                    fc.InsertKeyFrame(1f, 1f, _easeOut);
                    fc.Duration = TimeSpan.FromMilliseconds(240);
                    vc.StartAnimation("Opacity", fc);
                }
                if (lineElement != null)
                {
                    Visual vl = ElementCompositionPreview.GetElementVisual(lineElement);
                    ScalarKeyFrameAnimation fl = _compositor.CreateScalarKeyFrameAnimation();
                    fl.InsertKeyFrame(0f, 0.25f);
                    fl.InsertKeyFrame(1f, 1f, _easeOut);
                    fl.Duration = TimeSpan.FromMilliseconds(240);
                    vl.StartAnimation("Opacity", fl);
                }
            }
            catch { }
        }

        public void UpdatePerspectiveContainer(FrameworkElement perspectiveContainer, FrameworkElement mapHost)
        {
            if (perspectiveContainer == null || mapHost == null) return;
            try
            {
                if (!EnsureCompositor(perspectiveContainer)) return;
                float w = (float)perspectiveContainer.ActualWidth;
                float h = (float)perspectiveContainer.ActualHeight;
                if (w < 10f || h < 10f) return;

                Visual containerVisual = ElementCompositionPreview.GetElementVisual(perspectiveContainer);
                float hw = w * 0.5f;
                float hh = h * 0.5f;
                Matrix4x4 persp = Matrix4x4.CreateTranslation(-hw, -hh, 0f)
                    * new Matrix4x4(
                        1f, 0f, 0f, 0f,
                        0f, 1f, 0f, 0f,
                        0f, 0f, 1f, -1f / 1100f,
                        0f, 0f, 0f, 1f)
                    * Matrix4x4.CreateTranslation(hw, hh, 0f);
                containerVisual.TransformMatrix = persp;

                Visual hostVisual = ElementCompositionPreview.GetElementVisual(mapHost);
                hostVisual.CenterPoint = new Vector3(hw, h * 0.65f, 0f);
                hostVisual.RotationAxis = new Vector3(1f, 0f, 0f);
            }
            catch { }
        }

        public void SetNavigationPitch(FrameworkElement perspectiveContainer, FrameworkElement mapHost, bool active)
        {
            if (perspectiveContainer == null || mapHost == null) return;
            try
            {
                if (!EnsureCompositor(mapHost)) return;
                UpdatePerspectiveContainer(perspectiveContainer, mapHost);
                if (_navPitchActive == active) return;
                _navPitchActive = active;

                Visual hostVisual = ElementCompositionPreview.GetElementVisual(mapHost);
                float targetDeg = active ? -16.0f : 0.0f;

                ScalarKeyFrameAnimation tilt = _compositor.CreateScalarKeyFrameAnimation();
                tilt.InsertKeyFrame(1f, targetDeg, _easeOut);
                tilt.Duration = TimeSpan.FromMilliseconds(380);
                hostVisual.StartAnimation("RotationAngleInDegrees", tilt);

                Vector3KeyFrameAnimation scale = _compositor.CreateVector3KeyFrameAnimation();
                scale.InsertKeyFrame(1f, active ? new Vector3(1.12f, 1.12f, 1.0f) : new Vector3(1.0f, 1.0f, 1.0f), _easeOut);
                scale.Duration = TimeSpan.FromMilliseconds(380);
                hostVisual.StartAnimation("Scale", scale);
            }
            catch { }
        }

        public void StartGpsHaloPulse(FrameworkElement haloElement)
        {
            if (haloElement == null || _haloPulsing) return;
            try
            {
                if (!EnsureCompositor(haloElement)) return;
                Visual visual = ElementCompositionPreview.GetElementVisual(haloElement);
                float cx = (float)(haloElement.Width > 0 ? haloElement.Width * 0.5 : 17.0);
                float cy = (float)(haloElement.Height > 0 ? haloElement.Height * 0.5 : 17.0);
                visual.CenterPoint = new Vector3(cx, cy, 0f);

                Vector3KeyFrameAnimation scale = _compositor.CreateVector3KeyFrameAnimation();
                scale.InsertKeyFrame(0.0f, new Vector3(0.55f, 0.55f, 1.0f));
                scale.InsertKeyFrame(0.75f, new Vector3(1.45f, 1.45f, 1.0f), _easeInOut);
                scale.InsertKeyFrame(1.0f, new Vector3(1.55f, 1.55f, 1.0f));
                scale.Duration = TimeSpan.FromMilliseconds(1800);
                scale.IterationBehavior = AnimationIterationBehavior.Forever;

                ScalarKeyFrameAnimation opacity = _compositor.CreateScalarKeyFrameAnimation();
                opacity.InsertKeyFrame(0.0f, 0.65f);
                opacity.InsertKeyFrame(0.75f, 0.0f, _easeInOut);
                opacity.InsertKeyFrame(1.0f, 0.0f);
                opacity.Duration = TimeSpan.FromMilliseconds(1800);
                opacity.IterationBehavior = AnimationIterationBehavior.Forever;

                visual.StartAnimation("Scale", scale);
                visual.StartAnimation("Opacity", opacity);
                _haloPulsing = true;
            }
            catch { }
        }

        public void StopGpsHaloPulse(FrameworkElement haloElement)
        {
            if (haloElement == null || !_haloPulsing) return;
            try
            {
                Visual visual = ElementCompositionPreview.GetElementVisual(haloElement);
                visual.StopAnimation("Scale");
                visual.StopAnimation("Opacity");
                visual.Opacity = 0f;
                _haloPulsing = false;
            }
            catch { }
        }

        public void AnimatePuckRotation(UIElement arrowElement, double targetAngleDeg)
        {
            if (arrowElement == null) return;
            try
            {
                if (!EnsureCompositor(arrowElement)) return;
                Visual visual = ElementCompositionPreview.GetElementVisual(arrowElement);
                visual.CenterPoint = new Vector3(14f, 14f, 0f);
                visual.RotationAxis = new Vector3(0f, 0f, 1f);

                float target = (float)targetAngleDeg;
                if (!_hasPuckAngle)
                {
                    _lastPuckAngle = target;
                    _hasPuckAngle = true;
                    visual.RotationAngleInDegrees = target;
                    return;
                }

                float delta = ((target - _lastPuckAngle + 540f) % 360f) - 180f;
                float dest = _lastPuckAngle + delta;
                if (Math.Abs(delta) < 0.8f) return;

                ScalarKeyFrameAnimation rot = _compositor.CreateScalarKeyFrameAnimation();
                rot.InsertKeyFrame(0f, _lastPuckAngle);
                rot.InsertKeyFrame(1f, dest, _easeOut);
                rot.Duration = TimeSpan.FromMilliseconds(180);
                visual.StartAnimation("RotationAngleInDegrees", rot);
                _lastPuckAngle = ((dest % 360f) + 360f) % 360f;
            }
            catch { }
        }

        public void AnimatePanelEntrance(UIElement panel, float slideOffsetY)
        {
            if (panel == null) return;
            try
            {
                if (!EnsureCompositor(panel)) return;
                Visual visual = ElementCompositionPreview.GetElementVisual(panel);
                // On W10M 10586, never overwrite Visual.Offset (it overrides XAML VerticalAlignment="Bottom").
                // Animate GPU Opacity + gentle Scale instead so layout position stays 100% locked!
                ScalarKeyFrameAnimation fade = _compositor.CreateScalarKeyFrameAnimation();
                fade.InsertKeyFrame(0f, 0f);
                fade.InsertKeyFrame(1f, 1f, _easeOut);
                fade.Duration = TimeSpan.FromMilliseconds(200);
                visual.StartAnimation("Opacity", fade);

                FrameworkElement fe = panel as FrameworkElement;
                if (fe != null && fe.ActualWidth > 10 && fe.ActualHeight > 10)
                {
                    visual.CenterPoint = new Vector3((float)(fe.ActualWidth * 0.5), (float)(fe.ActualHeight * 0.5), 0f);
                    Vector3KeyFrameAnimation sc = _compositor.CreateVector3KeyFrameAnimation();
                    sc.InsertKeyFrame(0f, new Vector3(0.97f, 0.97f, 1.0f));
                    sc.InsertKeyFrame(1f, new Vector3(1.0f, 1.0f, 1.0f), _easeOut);
                    sc.Duration = TimeSpan.FromMilliseconds(200);
                    visual.StartAnimation("Scale", sc);
                }
            }
            catch { }
        }
    }
}
