#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC
precision highp float;
in vec3 vP, vN, vW;
out vec4 o;
uniform vec3 uHalf, uCase, uEdge;
uniform mat3 uRot;
uniform vec4 uIns;
uniform vec2 uFit;
uniform float uDim, uOp, uLit, uBack, uGrid;
uniform vec3 uSide, uTopC;
uniform vec2 uL;
uniform int uKind, uFlap;
uniform sampler2D uArt, uBk;
float ln(float d, float w) {
    float f=fwidth(d)+1e-4;
    return 1.-smoothstep(w, w+f*1.2, abs(d));
}
float st(float d) {
    float f=fwidth(d)+1e-4;
    return smoothstep(-f, f, d);
}
float hs(vec2 p) {
    return fract(sin(dot(p, vec2(12.99, 78.23)))*43758.5);
}
float ns(vec2 p) {
    vec2 i=floor(p), f=fract(p);
    f=f*f*(3.-2.*f);
    return mix(mix(hs(i), hs(i+vec2(1, 0)), f.x), mix(hs(i+vec2(0, 1)), hs(i+vec2(1, 1)), f.x), f.y);
}
float band(float x, float a, float b, float s) {
    return smoothstep(a-s, a+s, x)*(1.-smoothstep(b-s, b+s, x));
}
float env(vec3 R, float b) {
    float el=asin(clamp(R.y, -1., 1.))*57.3-uL.y*40., az=atan(R.x, R.z)*57.3+el*.42-uL.x*55.;
    return band(az, 60., 71., b)*band(el, -60., 64., b+6.)+.45*band(az, 76., 79., b)*band(el, -60., 64., b+6.)+.9*band(az, -74.,
            -48., b)*band(el, -48., 60., b+6.)+.7*band(az, -142., -122., b)+.45*band(az, 18., 24., b)*band(el, -20., 50., b+6.)+.85*
                    band(el, 58., 82., b+8.);
}
vec3 art(vec2 q) {
    vec2 u=(q-uIns.xy)/(2.*uIns.zw);
    vec2 a=u*uFit;
    vec3 c=texture(uArt, clamp(a+.5, .002, .998)).rgb;
    float in_=step(abs(a.x), .5)*step(abs(a.y), .5);
    return mix(uEdge, c, in_);
}
vec3 grd(vec3 c, vec2 q) {
    float l=max(ln(mod(q.x+3.5, 7.)-3.5, .12), ln(mod(q.y+3.5, 7.)-3.5, .12));
    return mix(c, uGrid>1.5?vec3(.55, .68, .86):c+vec3(.10, .11, .13), l*(uGrid>1.5?.6:.8));
}
// the way a carton closes: a lid folded over from the back and tucked down behind the front panel, with the little
// ears beside it. a runs along the seam, l is half its length
vec3 tuck(vec3 c, float z, float a, float l, float hz, inout vec3 dn) {
    float s=z-(hz-1.5), in_=step(abs(a), l-2.2);
    float paper=step(0., s+.12)*(1.-smoothstep(hz-.5, hz-.15, z));
    c=mix(c, vec3(.80, .77, .70)*(.9+.2*ns(vec2(a*2., z*9.))), paper*.62*in_);  // the cut edge of the board, bare
    c*=1.-.93*(1.-smoothstep(.10, .42, abs(s+.42)))*in_;  // the slot the lid goes down into
    float ear=abs(abs(a)-(l-2.4));
    c*=1.-.8*(1.-smoothstep(.06, .3, ear))*smoothstep(-hz, -hz+4., z)*step(z, hz-1.2);
    // where the lid ends and the ears show
    float r=length(vec2(max(abs(a)-(l-6.4), 0.), max(z-(hz-6.), 0.)))-4.;
    c*=1.-.45*(1.-smoothstep(.05, .35, abs(r)))*step(.01, max(abs(a)-(l-6.4), 0.)*max(z-(hz-6.), 0.));
    float hinge=z+hz-1.1;
    c=mix(c, vec3(.9, .88, .84), .20*(1.-smoothstep(.1, .5, abs(hinge))));
    float bow=.07*(1.-pow(z/hz, 2.))+.10*smoothstep(hz-7., hz-1.5, z);
    dn.z+=bow;
    c*=mix(1., .9, smoothstep(l-2.2, l-1.8, abs(a)));
    return c;
}
void main() {
    vec3 V=normalize(vec3(760., 30., 1650.)-vW), Vl=V*uRot, n=normalize(vN), an=abs(n), h=uHalf, p=vP, col=uCase, dn=vec3(0);
    float spec=.3, blur=3., emi=0.;
    bool fr=n.z>=an.x&&n.z>=an.y, bk=-n.z>=an.x&&-n.z>=an.y, lf=!fr&&!bk&&-n.x>=an.y, rt=!fr&&!bk&&n.x>=an.y,
            tp=!fr&&!bk&&!lf&&!rt&&n.y>0.;
    float sx=lf?1.:-1.;
    vec2 e=h.xy-abs(p.xy);
    float ed=min(e.x, e.y);
    if(uKind==0||uKind==4) {  // printed card
        spec=.13;
        blur=13.;
        float g=ns(p.xy*2.2)*.5+ns(p.xy*5.)*.5;
        if(fr) {
            col=art(p.xy);
            dn=vec3(p.xy/h.xy*vec2(.05, .035), 0.)+vec3(g-.5, ns(p.yx*2.4)-.5, 0.)*.022;
        } else if(bk) {
            col=uBack>.5?texture(uBk, vec2(.5-p.x/(2.*h.x), p.y/(2.*h.y)+.5)).rgb:uEdge*.55;
        } else if(lf||rt) {
            col=uKind==4?vec3(.9):uSide;
            if(uGrid>.5)col=grd(col, p.zy);
            col*=.97+.06*g;
            dn=vec3(0., ns(p.zy*2.4)-.5, ns(p.yz*2.2)-.5)*.03;
            dn.z+=(p.z/h.z)*.05;
            if(uFlap==2)col=tuck(col, p.z, p.y, h.y, h.z, dn);
            else if(uKind==0&&rt)col*=1.-.4*ln(p.z+h.z-2.6, .14);
        } else {
            col=uKind==4?vec3(.9):uTopC;
            col*=.97+.06*g;
            dn=vec3(ns(p.xz*2.4)-.5, 0., ns(p.zx*2.2)-.5)*.03;
            if(uFlap==1&&tp)col=tuck(col, p.z, p.x, h.x, h.z, dn);
        }
        float cr=max(1.-max(max(an.x, an.y), an.z), 0.);
        float fold=smoothstep(.02, .29, cr);
        col=mix(col, vec3(.93, .91, .87), fold*(.16+.26*ns(p.xy*.55+p.z)));
        if(fr)col=mix(col, vec3(.95, .93, .9), (1.-smoothstep(.0, .55, ed))*.13);
    } else if(uKind==1||uKind==2) {  // a plastic case with a printed sleeve under clear film
        bool cm=uKind==1;
        float c=cm?4.4:2.8, b=cm?5.2:3.4;
        spec=.26;
        blur=7.;
        dn=vec3(ns(p.xy*3.+p.z*3.)-.5, ns(p.yx*3.1+p.z)-.5, 0.)*.03;
        if(fr) {
            float s=min(min(h.x-b-p.x, h.y-c-abs(p.y)), 50.), m=st(s);
            vec3 a=art(p.xy-Vl.xy/max(Vl.z, .3)*.5);
            float lip=(1.-smoothstep(0., 1.6, e.x))*step(0., p.x);
            vec3 cs=uCase*(1.+.5*lip);
            cs*=1.-.55*ln(s+.35, .22);
            float nt=length((p.xy-vec2(h.x+3., 0.))/vec2(1., 1.55))-9.;
            cs*=cm?1.:mix(1., .55, (1.-st(nt)));
            col=mix(cs, a, m);
            if(m>.5) {
                spec=.42;
                blur=1.6;
                dn=vec3(ns(p.xy*.05)-.5, ns(p.yx*.06+7.)-.5, 0.)*.05+vec3(dn.x*.5, 0, 0);
            }
        } else if(bk) {
            float s=min(min(h.x-b+p.x*1., h.y-c-abs(p.y)), 50.), m=st(s);
            col=mix(uCase, uBack>.5?texture(uBk, vec2(.5-p.x/(2.*h.x), p.y/(2.*h.y)+.5)).rgb:uEdge*.4, m);
            if(m>.5) {
                spec=.4;
                blur=1.6;
                dn*=.3;
            }
        } else if(lf) {
            float s=h.y-c-abs(p.y), m=st(s), z=p.z/h.z*.5+.5;
            vec3 sp=uSide;
            if(uGrid>.5)sp=grd(sp, p.zy);
            col=mix(uCase*(1.-.5*ln(s+.35, .22)), sp, m);
            if(m>.5) {
                spec=.42;
                blur=1.6;
            }
            dn=vec3(0, 0, p.z/h.z*.22);
        } else {
            float a=tp?p.x:p.y, l=tp?h.x:h.y;
            col=uCase*(1.-.78*ln(p.z, .24));
            col+=uCase*.6*ln(p.z-.42, .16)+.05*ln(p.z-.42, .16);
            float in2=st(l-(cm?7.:9.)-abs(a))*st(h.z-(cm?5.:2.6)-abs(p.z));
            dn.z+=.18*sign(p.z)*(1.-in2);
            col*=mix(1., .86, in2);
            if(rt) {
                float k=abs(abs(p.y)-h.y*.52)-5.;
                col*=1.-.4*ln(k, .25);
            }
            if(cm&&tp) {
                float t=abs(abs(p.x)-h.x*.45)-7.;
                col*=1.-.45*ln(t, .3)*step(abs(p.z), 4.);
            }
        }
        if(uCase.g>uCase.r*1.35) {
            float rim=1.-smoothstep(0., 9., ed);
            emi=.10*rim+.16*pow(1.-max(dot(n, Vl), 0.), 2.);
        }  // the green one lets light through
    } else {  // a jewel case: paper behind clear, hard plastic
        spec=.62;
        blur=.9;
        vec2 q=p.xy-Vl.xy/max(Vl.z, .28)*1.7;
        vec3 tray=uCase;
        float hinge=-h.x+15.;
        if(fr) {
            vec2 b=abs(q-uIns.xy)-uIns.zw;
            float ib=-max(b.x, b.y), m=st(ib);
            vec2 q2=p.xy-Vl.xy/max(Vl.z, .28)*3.4;
            float rb=sin(q2.y*6.2832/1.55);
            float col1=step(abs(q2.x+h.x-6.6), 3.7)*step(abs(q2.y), h.y-9.);
            vec3 t=tray*(1.+col1*(.9*rb+.6))+col1*.05*max(rb, 0.);
            t*=1.-.5*ln(q2.x-hinge+1.2, .3);
            col=mix(t, art(q), m);
            col*=1.-.35*smoothstep(1.6, 0., ib)*m*step(q.x, uIns.x);
            vec2 tb=vec2(abs(p.x-uIns.x)-uIns.z*.52, abs(p.y)-h.y+1.2);
            float r=length(tb*vec2(1., 1.25))-6.2;
            col+=.16*ln(r, .2)*step(3., h.y-abs(p.y)+3.)+.035*(1.-st(r));
            col+=.17*ln(p.x-hinge-.2, .13);
            col+=.42*(1.-smoothstep(.1, .75, ed))+.12*ln(ed-1.7, .12);
            dn=vec3(ns(p.xy*.02), ns(p.yx*.02), 0.)*.012;
        } else if(lf) {
            float s=h.y-5.-abs(p.y), m=st(s), z=(p.z-Vl.z/max(-Vl.x, .3)*.9)/h.z*.5+.5;
            col=mix(tray*1.3, uSide, m*st(h.z-1.1-abs(p.z)));
            float cc=length(vec2(p.z, abs(p.y)-h.y+2.7))-1.35;
            col+=.4*ln(cc, .14);
            col+=.42*(1.-smoothstep(.1, .6, min(h.z-abs(p.z), h.y-abs(p.y))))+.3*ln(p.z-h.z+2.6, .12);
        } else if(bk) {
            col=uBack>.5?texture(uBk, vec2(.5-p.x/(2.*h.x), p.y/(2.*h.y)+.5)).rgb:uEdge*.4;
            col+=.4*(1.-smoothstep(.1, .75, ed));
        } else {
            float z=p.z-Vl.z/max(abs(tp?Vl.y:Vl.x), .3)*.6;
            col=tray*1.6;
            col=mix(col, vec3(.86), ln(z-h.z+2.5, .34)*.9);
            col=mix(col, vec3(.8), ln(z+h.z-1.5, .2)*.7);
            col+=.34*ln(p.z-h.z+3.6, .13)+.22*ln(p.z+h.z-2.4, .13);
            float l=tp?h.x-abs(p.x):h.y-abs(p.y);
            col+=.45*(1.-smoothstep(.1, .6, min(h.z-abs(p.z), l)));
        }
    }
    vec3 N=normalize(uRot*normalize(n+dn));
    float nv=max(dot(N, V), 0.), df=.33+.74*max(dot(N, normalize(vec3(-.16+uL.x*.5, .5+uL.y*.4, .85))), 0.)+uLit, F=.05+.95*
            pow(1.-nv, 5.);
    vec3 R=reflect(-V, N);
    float s=env(R, blur)*spec*(.42+1.6*F);
    vec3 c=(col*df+vec3(1., .985, .96)*s)*(1.-uDim)+col*emi*2.2;
    float gl=pow(1.-nv, 1.5)*smoothstep(-.15, .75, dot(N, normalize(vec3(.62+uL.x*.6, .66, -.42))))+.30*pow(1.-nv, 2.5)*
            smoothstep(0., .8, dot(N, vec3(-.8, .5, -.3)));
    c+=vec3(1., .62, .13)*gl*(.34+.75*uDim);
    o=vec4(c*uOp, uOp);
}
