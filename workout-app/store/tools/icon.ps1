param($Root = (Resolve-Path "$PSScriptRoot\..\..").Path, $Out = $env:TEMP)
Add-Type -ReferencedAssemblies System.Drawing -TypeDefinition @'
using System;using System.Drawing;using System.Drawing.Imaging;using System.Drawing.Drawing2D;
public static class Ic{
 static int M(int v){const int a=6,b=936;if(v<a)v=2*a-v;if(v>b)v=2*b-v;return Math.Max(a,Math.Min(b,v));}
 // span px of the source around (512,528), edges mirrored
 static Bitmap Square(Bitmap s,int span){var o=new Bitmap(span,span,PixelFormat.Format32bppArgb);int x0=512-span/2,y0=528-span/2;
  for(int y=0;y<span;y++)for(int x=0;x<span;x++)o.SetPixel(x,y,s.GetPixel(M(x0+x),M(y0+y)));return o;}
 static Bitmap Fit(Bitmap s,int n){var o=new Bitmap(n,n,PixelFormat.Format32bppArgb);using(var g=Graphics.FromImage(o)){g.InterpolationMode=InterpolationMode.HighQualityBicubic;g.PixelOffsetMode=PixelOffsetMode.HighQuality;using(var a=new ImageAttributes()){a.SetWrapMode(WrapMode.TileFlipXY);g.DrawImage(s,new Rectangle(0,0,n,n),0,0,s.Width,s.Height,GraphicsUnit.Pixel,a);}}return o;}
 static Bitmap Mono(Bitmap s){var o=new Bitmap(s.Width,s.Height,PixelFormat.Format32bppArgb);
  for(int y=0;y<s.Height;y++)for(int x=0;x<s.Width;x++){var c=s.GetPixel(x,y);int max=Math.Max(c.R,Math.Max(c.G,c.B)),min=Math.Min(c.R,Math.Min(c.G,c.B));int sx=x+512-s.Width/2,sy=y+528-s.Height/2;double a=0;
   bool inside=sx>190&&sx<834&&sy>225&&sy<830;
   if(max<=95&&sx>552&&sx<630&&sy>312&&sy<372)a=1;
   if(inside&&max>95){float h=c.GetHue();double sat=(max-min)/(double)max;
    if(sat<.3)a=.38;else if(h<70||h>330)a=.38;
    else if(sy>555&&sy<612&&(sx<392||(h<172&&(sx<405||sx>600))))a=.38;
    else if(sy>757&&sx>465&&sx<560)a=.38;
    else a=1;}
   o.SetPixel(x,y,Color.FromArgb((int)(a*255),0,0,0));}return o;}
 static Bitmap Mask(Bitmap i,int n,double r,Color? tint,Color bg){int c=i.Width*2/3;var crop=i.Clone(new Rectangle((i.Width-c)/2,(i.Width-c)/2,c,c),PixelFormat.Format32bppArgb);
  if(tint!=null)for(int y=0;y<c;y++)for(int x=0;x<c;x++)crop.SetPixel(x,y,Color.FromArgb(crop.GetPixel(x,y).A,tint.Value));
  var o=new Bitmap(n,n);using(var g=Graphics.FromImage(o)){g.SmoothingMode=SmoothingMode.AntiAlias;g.InterpolationMode=InterpolationMode.HighQualityBicubic;float d=(float)(r*n*2);var p=new GraphicsPath();p.AddArc(0,0,d,d,180,90);p.AddArc(n-d,0,d,d,270,90);p.AddArc(n-d,n-d,d,d,0,90);p.AddArc(0,n-d,d,d,90,90);p.CloseFigure();g.FillPath(new SolidBrush(bg),p);g.SetClip(p);g.DrawImage(crop,0,0,n,n);}return o;}
 public static void Run(string src,string res,string store,string prev){var s=new Bitmap(src);
  var sq=Square(s,1400);var fg=Fit(sq,432);fg.Save(res+"/ic_launcher_foreground.png",ImageFormat.Png);
  var mo=Fit(Mono(sq),432);mo.Save(res+"/ic_launcher_mono.png",ImageFormat.Png);
  var st=Fit(Square(s,800),512);st.Save(store+"/icon-512.png",ImageFormat.Png);
  var e=s.GetPixel(60,512);Console.WriteLine("edge #{0:X2}{1:X2}{2:X2}",e.R,e.G,e.B);
  var pv=new Bitmap(1000,460);using(var g=Graphics.FromImage(pv)){g.Clear(Color.FromArgb(232,236,240));g.DrawImage(Mask(fg,200,.5,null,Color.Black),20,20);g.DrawImage(Mask(fg,200,.28,null,Color.Black),240,20);
   g.DrawImage(Mask(mo,200,.28,Color.FromArgb(20,60,45),Color.FromArgb(200,230,210)),460,20);g.DrawImage(Mask(fg,48,.28,null,Color.Black),690,40);g.DrawImage(Mask(fg,72,.5,null,Color.Black),760,30);g.DrawImage(Mask(mo,48,.28,Color.FromArgb(20,60,45),Color.FromArgb(200,230,210)),860,40);g.DrawImage(st,20,240,200,200);}
  pv.Save(prev,ImageFormat.Png);}
}
'@
$src=(Get-ChildItem "$Root/store" -Filter 'icon-*.jpg')[0].FullName
[Ic]::Run($src,"$Root/app/src/main/res/drawable-nodpi","$Root/store","$Out/icon-preview.png")
"preview: $Out\icon-preview.png"
