using System;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace StreamDesktop {
    // The CheckBox owns input and accessibility. This element only draws the sky.
    sealed class SkySwitch : FrameworkElement {
        static readonly DependencyProperty NightProperty = DependencyProperty.Register(
            "Night", typeof(double), typeof(SkySwitch),
            new FrameworkPropertyMetadata(0.0, FrameworkPropertyMetadataOptions.AffectsRender));

        public SkySwitch() { Width = 84; Height = 36; }

        public void SetNight(bool dark, bool animate) {
            double from = (double)GetValue(NightProperty);
            double to = dark ? 1 : 0;
            BeginAnimation(NightProperty, null);
            SetValue(NightProperty, to);
            if (!animate || !SystemParameters.ClientAreaAnimation || from == to) return;
            var motion = new DoubleAnimation(from, to, TimeSpan.FromMilliseconds(720 * Math.Abs(to - from))) {
                EasingFunction = new CubicEase { EasingMode = EasingMode.EaseInOut },
                FillBehavior = FillBehavior.Stop
            };
            BeginAnimation(NightProperty, motion);
        }

        static Brush Mix(int day, int night, double t) {
            Func<int, byte> channel = shift => (byte)(((day >> shift) & 255) * (1-t) + ((night >> shift) & 255) * t);
            return new SolidColorBrush(Color.FromRgb(channel(16), channel(8), channel(0)));
        }

        protected override void OnRender(DrawingContext dc) {
            double n = (double)GetValue(NightProperty);
            double x = 18 + 48 * n;
            var bounds = new Rect(0,0,84,36);
            var track = new RectangleGeometry(bounds,18,18);
            dc.PushClip(track);
            dc.DrawRectangle(Mix(0x4AA9EB,0x152036,n), null, bounds);
            Action<Brush,double,double,double> circle = (b,cx,cy,r) => dc.DrawEllipse(b,null,new Point(cx,cy),r,r);
            var halo = new SolidColorBrush(Color.FromArgb(23,255,255,255));
            for (int i=0; i<3; i++) circle(halo,x,18,39-i*9);
            dc.PushOpacity(1-n);
            dc.PushTransform(new TranslateTransform(0,n*29));
            var cloud = Mix(0xA8DDFF,0,0);
            circle(cloud,32,34,11); circle(cloud,47,30,9);
            circle(cloud,64,26,12); circle(cloud,83,15,13);
            cloud = Mix(0xDDF3FF,0,0);
            circle(cloud,40,39,10); circle(cloud,56,37,11);
            circle(cloud,69,32,10); circle(cloud,85,25,14);
            dc.Pop();
            dc.Pop();
            dc.PushOpacity(n);
            Action<double,double,double> star = (cx,cy,r) => {
                dc.PushTransform(new TranslateTransform(cx,cy-20*(1-n)));
                dc.PushTransform(new ScaleTransform(r,r));
                dc.DrawGeometry(Brushes.White,null,Geometry.Parse("M0,-1 L.3,-.3 1,0 .3,.3 0,1 -.3,.3 -1,0 -.3,-.3 Z"));
                dc.Pop();
                dc.Pop();
            };
            star(14,10,2.4); star(36,25,2.1); star(46,9,1.8);
            circle(Brushes.White,10,22,.9); circle(Brushes.White,25,16,.8);
            circle(Brushes.White,28,7,.7); circle(Brushes.White,19,28,.8);
            dc.Pop();
            dc.DrawRectangle(new LinearGradientBrush(Color.FromArgb(87,0,0,0),Color.FromArgb(0,0,0,0),90),null,new Rect(0,0,84,7));
            circle(new SolidColorBrush(Color.FromArgb(53,0,0,0)),x,20,15);
            circle(Mix(0xF49B13,0x8D9BB2,n),x,18,14.5);
            circle(Mix(0xFFD538,0xD8E1ED,n),x,17.3,14);
            var crater = new SolidColorBrush(Color.FromArgb((byte)(230*n),153,170,192));
            circle(crater,x-5,17,4); circle(crater,x+2,10,2.2); circle(crater,x+6,23,3);
            dc.DrawGeometry(null,new Pen(new SolidColorBrush(Color.FromArgb(96,147,168,200)),2),track);
            dc.Pop();
        }
    }
}
