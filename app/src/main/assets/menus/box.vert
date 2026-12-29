#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC
in vec3 aN;
in vec3 aS;
uniform vec3 uHalf, uPos;
uniform float uR, uK;
uniform vec2 uView;
uniform mat3 uRot;
out vec3 vP, vN, vW;
void main() {
    vec3 p=aS*(uHalf-uR)+aN*uR;
    vP=p;
    vN=aN;
    vec3 w=uRot*(p*uK)+uPos;
    float k=(1650.-w.z)/1650.;
    vec2 pp=vec2(760., 30.), s=pp+(w.xy-pp)/k;
    gl_Position=vec4((s.x+uView.x-uView.y)/uView.y*k, s.y/480.*k, -w.z/4000.*k, k);
    vW=w;
}
