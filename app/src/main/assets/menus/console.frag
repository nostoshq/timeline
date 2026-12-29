#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC
precision highp float;
in vec2 vU;
out vec4 o;
uniform sampler2D uC, uN, uS, uS2;
uniform vec2 uSz, uT, uL;
uniform float uOn, uPw, uOp, uHas, uSl, uK, uAr;
uniform int uMd;
uniform vec2 uCe;
uniform vec4 uGl;
uniform vec4 uLd[2];
uniform vec4 uLc[2];
uniform mat3 uH, uH2;
float h1(vec2 c) {
    return fract(sin(dot(c, vec2(127.1, 311.7)))*43758.5453);
}
vec3 at(vec2 p, float l) {
    return textureLod(uC, vec2(p.x/uSz.x, 1.-p.y/uSz.y), l).rgb;
}
float ins(vec2 p) {
    return p.x<0.||p.y<0.||p.x>uSz.x||p.y>uSz.y?0.:step(.5, textureLod(uN, vec2(p.x/uSz.x, 1.-p.y/uSz.y), 0.).g);
}
vec3 Q(vec3 c, float n) {
    return floor(c*n+.5)/n;
}
float lm(vec3 c) {
    return dot(c, vec3(.3, .59, .11));
}
float b2(vec2 a) {
    a=floor(a);
    return fract(a.x/2.+a.y*a.y*.75);
}
vec3 px(vec2 p, float z, float n) {
    vec2 c=(floor(p/z)+.5)*z;
    return Q(at(c, log2(z)-.5), n);
}
vec3 dmg(float l) {
    return l<.28?vec3(.06, .22, .06):l<.5?vec3(.19, .38, .19):l<.74?vec3(.55, .67, .06):vec3(.61, .74, .06);
}
// each console comes up the way its own hardware puts a picture on a screen, in two waves: first its pixels, then
// those pixels resolve into the photograph
float R(float s) {
    return clamp((uAr-.40-s*.34)/.24, 0., 1.);
}
vec3 st3(vec2 p, float z, float n, float r, vec3 o) {
    return r<=0.?px(p, z, n):r<.32?px(p, z*.5, n*2.+1.):mix(px(p, z*.25, 31.), o, smoothstep(.45, 1., r));
}
void arr(vec2 p, inout vec3 c, out float m) {
    float a=uAr, T=a*2.3, s=0., ta, r;
    vec2 S=uSz;
    vec3 o=c;
    bool on=true;
    m=0.;
    if(a<=0.)return;
    if(a>=1.) {
        m=1.;
        return;
    }
    if(uMd==0) {
        s=(floor(p.y/9.)*9.+p.x/S.x*9.)/S.y;
        ta=T-s;
        r=R(s);
        vec2 z=vec2(36., 9.);
        c=Q(at((floor(p/z)+.5)*z, 3.5), 4.);
        z/=3.;
        if(r>0.)c=Q(at((floor(p/z)+.5)*z, 2.), 12.);
        c=mix(c, o, smoothstep(.45, 1., r));
        if(ta<.03||(r>0.&&r<.05))c=vec3(1., .86, .45);
        on=ta>0.;
    }  // 2600: the beam draws it in fat lines, then comes round again with the detail
    else if(uMd==1) {
        vec2 n=ceil(S/80.), t=floor(p/80.);
        s=(t.y*n.x+t.x)/(n.x*n.y);
        ta=T-s;
        c=st3(p, 10., 4., R(s), o);
        on=ta>0.;
    }  // NES: tile after tile, then each tile sharpens in the same order
    else if(uMd==2) {
        float z=84.*pow(1.-min(a/.94, 1.), 1.5);
        z=z>4.?floor(z/4.)*4.:z>1.6?2.:1.;
        c=z>1.5?px(p, z, 31.):o;
        c=mix(c, o, smoothstep(.84, 1., a))*min(1., floor(a*30.)/15.);
    }  // Super Nintendo: its own mosaic, all the way down to nothing, and the fade up in fifteen steps
    else if(uMd==3) {
        float n=floor(p.y/7.), e=1.-clamp(a*2.3-h1(vec2(n, 3.))*.45, 0., 1.);
        e*=e;
        vec2 u=p+vec2((mod(n, 2.)*2.-1.)*e*S.x*1.15, 0.);
        on=ins(u)>.5;
        r=R(p.y/S.y);
        float k=mod(floor(p.x/4.), 2.);
        c=mix(px(u, 8., 7.), mix(px(p, 4., 15.), o, smoothstep(.5, 1., r)), step(.06+.42*k, r));
    }  // Genesis: every line scrolled on its own, then its striped dither, column by column
    else if(uMd==4) {
        float d=floor((1.-min(a/.44, 1.))*S.y/8.)*8.;
        vec2 u=p+vec2(0., d);
        on=ins(u)>.5;
        r=R(floor(p.y/8.)*8./S.y);
        c=r<=0.?dmg(lm(at((floor(u/8.)+.5)*8., 2.5))):r<.22?Q(vec3(lm(at((floor(p/8.)+.5)*8., 2.5))), 3.):st3(p, 8., 5.,
                (r-.22)/.78+.001, o);
    }  // Game Boy: four greens drop in from the top, turn to the four grays, then to the thing itself
    else if(uMd==5) {
        s=floor(p.y/8.)*8./S.y*.6+floor(p.x/32.)*32./S.x*.4;
        ta=T-s*.8;
        c=px(p, 8., 4.);
        c=ta<.45?dmg(lm(c)):c;
        on=ta>0.;
        r=R(s);
        if(r>0.)c=st3(p, 8., 8., r, o);
    }  // Color: the same greens, then the palettes arrive, then the detail
    else if(uMd==6) {
        vec2 u=(floor(p/9.)+.5)*9.;
        s=(u.x+u.y*.6)/(S.x+S.y*.6);
        ta=T-s;
        r=R(s);
        vec3 w=.55+.45*cos(6.283*(s*2.+a+vec3(0., .33, .67)));
        c=st3(p, 9., 15., r, o);
        if(ta<.12||(r>0.&&r<.10))c=w;
        on=ta>0.;
    }  // Advance: the band of color from its start-up; a second, thinner one leaves the photo behind it
    else if(uMd==7) {
        vec2 u=p/86., f=fract(u);
        float t=step(1., f.x+f.y);
        vec2 k0=floor(u);
        s=h1(k0+t*.37);
        ta=T-s;
        float q=clamp((a-.24-s*.24)/.48, 0., 1.);
        c=q<=0.?at((k0+.333+t*.333)*86., 5.5)*(.9+.2*t):at(p, 5.2*(1.-q));
        c=mix(c, o, smoothstep(.7, 1., q));
        on=ta>0.;
    }  // N64: flat triangles, then its soft blurred texture coming into focus
    else if(uMd==8) {
        vec2 w=p+3.*vec2(floor(2.*sin(p.y*.02+floor(a*22.))), floor(2.*sin(p.x*.017+floor(a*22.)*1.7)))*step(a, .5),
                u=w/70., f=fract(u);
        float t=step(f.x, f.y);
        vec2 k0=floor(u);
        s=(1.-p.y/S.y)*.6+h1(k0+t*.41)*.35;
        ta=T-s;
        r=R(s);
        vec3 b=ta<.42?at((k0+(t>.5?vec2(.333, .667):vec2(.667, .333)))*70., 5.):at((floor(p/5.)+.5)*5., 2.);
        vec2 g=p/5.;
        float th=b2(g*.5)*.25+b2(g);
        c=Q(b+(th-.47)*.22, 6.);
        if(r>th*.95+.02)c=o;
        on=ta>0.;
    }  // PlayStation: triangles that shake, and its dither, which thins out until only the photo is left
    else if(uMd==9) {
        vec2 k0=floor(p/92.), f=fract(p/92.)-.5;
        s=h1(k0)*.9;
        ta=T-s;
        r=R(h1(k0+3.));
        float g=clamp(ta*3.2, .001, 1.), k=mod(floor(p.x/6.)+floor(p.y/6.), 2.);
        on=ta>0.&&max(abs(f.x), abs(f.y))<.5*g;
        c=px((k0+.5+f/g)*92., 8., 31.);
        if(r>.08+.5*k)c=o;
    }  // Saturn: square sprites growing into place, then its checkered see-through mesh fills in
    else if(uMd==10) {
        vec2 d=(p-uCe*S)/S.x*2.;
        float q=length(d)*1.25, n=3., an=atan(d.y, d.x)/6.2832+.5;
        s=clamp((floor(q*n-an+1.)+an)/(n+1.9), 0., 1.);
        ta=T-s;
        r=R(s);
        c=st3(p, 8., 15., r, o);
        if(ta<.012||(r>0.&&r<.05))c=vec3(1., .55, .2);
        on=ta>0.;
    }  // Dreamcast: the swirl draws the pixels, and a second swirl the photo
    else if(uMd==11) {
        float k0=floor(p.x/30.), k=mod(floor(p.y/4.), 2.);
        s=(1.-p.y/S.y)*.55+h1(vec2(k0, 9.))*.45;
        ta=T-s;
        r=R(s);
        c=px(p, 8., 31.);
        if(ta<.55&&k>.5)c*=.28;
        if(ta<.03)c=vec3(.62, .76, 1.);
        if(r>.06+.5*k)c=o;
        on=ta>0.;
    }  // PS2: the towers rise, then two interlaced fields, one after the other
    else if(uMd==12) {
        vec2 k0=floor(p/64.), d=k0-floor(S/128.);
        float q=max(abs(d.x), abs(d.y)), an=atan(d.y, d.x)/6.2832+.5;
        s=clamp((q+an)/(floor(max(S.x, S.y)/128.)+1.6), 0., 1.);
        ta=T-s;
        r=R(s);
        float z=r<=0.?64.:r<.3?32.:16.;
        vec2 f=fract(p/z);
        c=at((floor(p/z)+.5)*z, log2(z)-1.);
        c=mix(vec3(.31, .27, .50), c, smoothstep(.12, .27, lm(c)));
        c=c*(min(f.x, f.y)<.12?1.3:max(f.x, f.y)>.88?.64:1.);
        c=mix(c, o, smoothstep(.5, 1., r));
        on=ta>0.;
    }  // GameCube: cube by cube round and out, each splitting into smaller cubes until there are none
    else if(uMd==13) {
        vec2 u=(floor(p/7.)+.5)*7., d=(u-uCe*S)/S.x;
        float w=atan(d.y, d.x);
        s=clamp(length(d*vec2(1., 1.35))*1.35+.05*sin(w*7.)+.03*sin(w*13.+2.), 0., 1.);
        ta=T-s;
        r=R(s);
        vec3 g=vec3(.30, .92, .16)*(lm(at(u, 2.3))*1.5+.04);
        c=ta<.05?vec3(.72, 1., .3):r<=0.?g:r<.07?vec3(.72, 1., .3):mix(mix(g, px(p, 3.5, 31.), smoothstep(.05, .4, r)), o,
                smoothstep(.45, 1., r));
        on=ta>0.;
    }  // Xbox: out from the jewel in green, and a second pulse brings the color
    else if(uMd==14) {
        s=floor(p.x/12.)*12./S.x;
        ta=T-s;
        r=R(s);
        c=ta<.05?vec3(.45, .83, 1.):mix(px(p, 8., 31.), vec3(.70, .90, 1.), .5);
        c=mix(c, o, smoothstep(0., 1., r));
        on=ta>0.;
    }  // Wii: the blue light from the slot passes over it, then softly goes out
    else if(uMd==15) {
        float y=246.+.3*(p.x-26.);
        s=clamp(abs(floor((p.y-y)/8.)*8.)/(S.y*.42), 0., 1.);
        ta=T-.12-.88*s;
        vec2 tp=vec2(S.x*.42, S.y*.70);
        float d=length(floor(p/4.)*4.-tp)/S.y;
        r=R(clamp(d*1.15, 0., 1.));
        c=st3(p, 8., 15., r, o);
        if(r>0.&&r<.05)c=vec3(.85, .95, 1.);
        on=ta>0.;
    }  // DS: both halves open from the hinge, then one tap on the lower screen and the ring clears it
    else if(uMd==16) {
        vec2 n=ceil(S/64.), t=floor(p/64.);
        s=(t.x*n.y+t.y)/(n.x*n.y);
        ta=T-s;
        c=st3(p, 8., 3., R(s), o);
        on=ta>0.;
    }  // Master System: tiles by the column, four steps a color, then the rest of the colors
    else if(uMd==17) {
        float x=floor(p.x/9.)*9.;
        s=1.-x/S.x;
        ta=T-s;
        r=R(s);
        float g=(1.-r)*36.;
        c=mix(st3(p, 9., 15., r, o), px(p+vec2(g, 0.), 9., 15.), .5*(1.-smoothstep(.2, 1., r)));
        on=ta>0.;
    }  // Game Gear: a slow screen; the smear catches up with itself
    else if(uMd==18) {
        vec2 k0=floor(p/60.);
        s=mod(k0.x+k0.y, 2.)*.55+h1(k0)*.4;
        ta=T-s;
        c=st3(p, 10., 7., R(s), o);
        on=ta>0.;
    }  // TurboGrafx: big sprites, every other one first
    else if(uMd==19) {
        vec2 d=p-uCe*S;
        float q=length(d)/30., an=atan(d.y, d.x)/6.2832+.5;
        s=clamp((floor(q)+an)/(S.x*.86/30.), 0., 1.);
        ta=T-s;
        r=R(s);
        c=st3(p, 8., 15., r, o);
        if(ta<.006||(r>0.&&r<.02))c=vec3(.9, .95, 1.);
        on=ta>0.;
    }  // the CD add-ons: read off the disc from the middle out, a rough pass and a fine one
    else {
        float y=p.y/S.y;
        vec2 k0=floor(p/36.), f=fract(p/36.);
        float n=floor(a*18.);
        r=R(y);
        if(a<.30+.18*y) {
            vec2 g=vec2(h1(k0+n), h1(k0+n+7.))*floor(S/36.);
            c=Q(at((floor(g)+f)*36., 2.), 3.)*(.35+.9*vec3(step(.4, h1(k0+n+1.)), step(.4, h1(k0+n+2.)), step(.4, h1(k0+n+3.))));
        } else c=st3(p, 8., 7., r, o);
    }  // arcade: memory full of garbage, the check passes, then it sharpens line by line
    m=on?1.:0.;
}
void main() {
    vec2 q=vU*uSz, m0=uSz*.5;
    q.x+=uT.x*(vU.y-.5)*220.;
    q.y=m0.y+(q.y-m0.y)*(1.+uT.y*.55);
    vec2 k=q/uSz;
    float inn=step(0., k.x)*step(k.x, 1.)*step(0., k.y)*step(k.y, 1.);
    vec2 t=vec2(k.x, 1.-k.y);
    vec3 nm=texture(uN, t).rgb;
    float one=max(fwidth(q.x), .0001), sd=(nm.g-.5)*26., A=clamp(sd/one+.5, 0., 1.)*inn, ow=1.25/uK, ol=clamp((ow-abs(sd+ow*
            .35))/one+.5, 0., 1.)*inn;
    vec3 ph=texture(uC, t).rgb;
    float f=0.;
    ph*=1.+.10*(1.-smoothstep(0., 1.1, length(k-vec2(.30-uL.x*.5, .85+uL.y*.3))))-.04;
    vec3 gold=vec3(.996, .741, .122);
    arr(q, ph, f);
    for(int j=0;j<2;j++) {
        if(uHas<float(j)+.5)break;
        vec3 h=(j==0?uH:uH2)*vec3(k, 1.);
        vec2 z=h.xy/h.z;
        vec2 fw=fwidth(z);
        vec2 e0=smoothstep(-fw, fw, z)*smoothstep(-fw, fw, 1.-z);
        float m=e0.x*e0.y;
        vec2 u1=vec2(z.x, 1.-z.y);
        if(uGl.w>.5)u1.y=j==0?max(.5+.5*u1.y, .503):min(.5*u1.y, .497);
        vec3 pic=(j==0||uGl.w>.5?textureGrad(uS, u1, dFdx(u1), dFdy(u1)):textureGrad(uS2, u1, dFdx(u1), dFdy(u1))).rgb;
        float Lp=pow(clamp(dot(pic, vec3(.3, .6, .1))*1.25, 0., 1.), .9);
        vec3 lcd=ph*mix(vec3(.26, .34, .24), vec3(1.06), Lp);
        // the picture lies under the glass: as bright as that screen was, and in the photograph's own shade where
        // the frame throws one
        float sh=clamp(lm(texture(uC, t).rgb)/uGl.x, 0., 1.);
        vec3 lit=(mix(vec3(lm(pic)), pic, uGl.z)*.94+.045)*uGl.y*sh;
        ph=mix(ph, uSl>.5?lcd:lit, m*uPw);
        nm.r*=1.-m;
    }
    for(int i=0;i<2;i++) {
        float r=uLd[i].z;
        if(r>0.) {
            vec2 l0=vec2(q.x-uLd[i].x, q.y-uLd[i].y);
            l0.x+=l0.y*uLc[i].a;
            float sg=uLd[i].w;
            l0.y=max(abs(l0.y)-sg, 0.)*sign(l0.y);
            float l=length(l0);
            float c1=1.-smoothstep(r-one, r+one, l), c2=1.-smoothstep(0., r*.9, l);
            ph=mix(ph, uLc[i].rgb*(.80+.2*c2)+c2*.35, c1*uPw);
        }
    }
    vec3 dk=ph*vec3(1., .82, .52)*.10, body=mix(dk, ph, f);
    float ln=nm.r*(1.-f)*A;
    body=mix(body, gold*mix(.80, 1., f), ln*mix(.78, 1., f));
    float al=max(A, ol);
    vec3 col=mix(body*A/max(al, .001), gold*mix(.80, 1., uOn), ol);
    o=vec4(col*al*uOp, al*uOp);
}
