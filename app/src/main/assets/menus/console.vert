#version 300 es
// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 NOSTOS, LLC
in vec2 aQ;
uniform vec4 uR;
uniform float uView;
out vec2 vU;
void main() {
    vU=aQ*1.12-.06;
    vec2 s=uR.xy+(vU-.5)*uR.zw;
    gl_Position=vec4((s.x-uView)/uView, (480.-s.y)/480., 0., 1.);
}
