#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform Blur {
    vec4 data[40];
};

uniform sampler2D Scene;
layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

float roundedDistance(vec2 p, vec4 bounds, float radius) {
    vec2 q = abs(p - bounds.xy - bounds.zw * 0.5) - bounds.zw * 0.5 + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

/** 三角形有向距离（任意绕序都适用），返回负值表示在三角形内部。 */
float triangleDistance(vec2 p, vec2 p0, vec2 p1, vec2 p2) {
    vec2 e0 = p1 - p0;
    vec2 e1 = p2 - p1;
    vec2 e2 = p0 - p2;
    vec2 v0 = p - p0;
    vec2 v1 = p - p1;
    vec2 v2 = p - p2;
    vec2 pq0 = v0 - e0 * clamp(dot(v0, e0) / max(dot(e0, e0), 0.0001), 0.0, 1.0);
    vec2 pq1 = v1 - e1 * clamp(dot(v1, e1) / max(dot(e1, e1), 0.0001), 0.0, 1.0);
    vec2 pq2 = v2 - e2 * clamp(dot(v2, e2) / max(dot(e2, e2), 0.0001), 0.0, 1.0);
    float s = sign(e0.x * e2.y - e0.y * e2.x);
    vec2 d = min(min(vec2(dot(pq0, pq0), s * (v0.x * e0.y - v0.y * e0.x)),
                     vec2(dot(pq1, pq1), s * (v1.x * e1.y - v1.y * e1.x))),
                     vec2(dot(pq2, pq2), s * (v2.x * e2.y - v2.y * e2.x)));
    return -sqrt(d.x) * sign(d.y);
}

void main() {
    if (data[0].w < 0.5) {
        vec3 result = texture(Scene, texCoord).rgb * data[4].x;
        for (int i = 1; i <= int(data[0].z); ++i) {
            vec2 offset = data[0].xy * data[4 + i].y;
            result += (texture(Scene, texCoord + offset).rgb
                     + texture(Scene, texCoord - offset).rgb) * data[4 + i].x;
        }
        fragColor = vec4(result, 1.0);
        return;
    }

    vec2 p = vec2(gl_FragCoord.x, data[1].y - gl_FragCoord.y);
    vec4 bounds = data[2];
    float radius = data[3].x;
    float scale = max(data[3].z, 0.01);
    // data[8].z = 1：线段模式，data[9].xy/.zw 为两端点（物理像素），此时 data[3].x 为线宽的一半。
    // data[8].w = 1：三角形模式，data[10].xy/.zw 与 data[11].xy 为三个顶点（物理像素）。
    float d;
    if (data[8].w > 0.5) {
        d = triangleDistance(p, data[10].xy, data[10].zw, data[11].xy);
    } else if (data[8].z > 0.5) {
        vec2 pa = p - data[9].xy;
        vec2 ba = data[9].zw - data[9].xy;
        float along = clamp(dot(pa, ba) / max(dot(ba, ba), 0.0001), 0.0, 1.0);
        d = length(pa - ba * along) - radius;
    } else {
        d = roundedDistance(p, bounds, radius);
    }
    float aa = max(fwidth(d), 0.75);
    float shape = 1.0 - smoothstep(-aa * 0.5, aa * 0.5, d);

    // data[3].y = 环宽（物理像素，>0 时把形状挖成圆环）：内边缘 SDF 即 d + 环宽，
    // 环带内为 1、中心空洞为 0；环宽不小于半径时形状退化，按实心处理。
    float thickness = data[3].y >= radius ? 0.0 : data[3].y;
    float innerD = d + thickness;
    float edge = abs(d);
    if (thickness > 0.0) {
        shape *= smoothstep(-aa * 0.5, aa * 0.5, innerD);
        edge = min(edge, abs(innerD));
    }

    // data[8].xy = 圆弧起始角与扫过角（弧度）。不足整周时按极角裁剪，
    // 边界抗锯齿宽度取 1 像素对应的角宽，避免纹理坐标导数在接缝处失效。
    // data[11].z：1=沿角度淡出（起点最实、终点全透明），2=沿角度淡入（终点最实）。
    float angular = 1.0;
    float fade = 1.0;
    if (data[8].y > 0.0001) {
        vec2 q = p - (bounds.xy + bounds.zw * 0.5);
        float rel = mod(atan(q.y, q.x) - data[8].x, 6.28318530718);
        if (data[8].y < 6.2822) {
            float aaAngle = 1.0 / max(length(q), 1.0);
            angular = (1.0 - smoothstep(data[8].y - aaAngle, data[8].y + aaAngle, rel))
                    * smoothstep(0.0, aaAngle, rel);
        }
        if (data[11].z > 0.5) {
            float t = clamp(rel / data[8].y, 0.0, 1.0);
            fade = data[11].z < 1.5 ? (1.0 - t) * (1.0 - t) : t * t;
        }
    }
    float coverage = shape * angular * fade;

    // data[7].z = 1：液态玻璃（采样预模糊场景）；0：直接用半透明底色叠加到现有画面。
    // data[7].w = 1：覆盖此前已绘制的颜色（玻璃体不透明）；0：与之混合，保留已绘制的颜色。
    vec4 glassTint = data[5];
    float useGlass = data[7].z;
    float overwrite = data[7].w;
    vec3 sceneColor = texture(Scene, texCoord).rgb;
    vec3 body = useGlass > 0.5 ? mix(sceneColor, glassTint.rgb, glassTint.a) : glassTint.rgb;
    float bodyAlpha = (useGlass > 0.5 && overwrite > 0.5) ? 1.0 : glassTint.a;
    float rim = (1.0 - smoothstep(0.0, 0.85 * scale, edge)) * 0.12;
    float topLight = 1.0 - clamp((p.y - bounds.y) / max(bounds.w, 1.0), 0.0, 1.0);
    body += vec3(0.78, 0.84, 0.94) * rim * (0.45 + 0.55 * topLight);

    // Halo: data[7].y = 1 selects a colored glow (color/strength from data[6], reach from
    // data[7].x); 0 keeps the original neutral shadow + cool glow that the glass default uses.
    // 圆环的空洞一侧按到内边缘的距离计算，保证内外两侧都有过渡。
    float outsideDist = max(d, 0.0);
    if (thickness > 0.0) outsideDist = max(outsideDist, -innerD);
    float outside = outsideDist / scale;
    float glowSigma = max(data[7].x, 0.001);
    float custom = clamp(data[7].y, 0.0, 1.0);
    float shadow = exp(-0.5 * pow(outside / 3.0, 2.0)) * 0.25;
    float glow = exp(-0.5 * pow(outside / 1.8, 2.0)) * 0.14;
    vec3 origColor = vec3(0.43, 0.55, 0.74) * glow / max(shadow + glow, 0.001);
    float origAlpha = shadow + glow;
    // 自定义辉光的距离 data[7].x <= 0 表示关闭辉光（圆形/圆环/线段的默认行为）。
    float coloredGlow = data[7].x > 0.0
            ? exp(-0.5 * pow(outside / glowSigma, 2.0)) * 0.45 * max(data[6].a, 0.0) : 0.0;
    float outsideAlpha = mix(origAlpha, coloredGlow, custom) * (1.0 - coverage) * angular * fade;
    float bodyCoverage = coverage * bodyAlpha;
    float alpha = bodyCoverage + outsideAlpha;
    if (alpha < 0.001) discard;
    vec3 outer = mix(origColor, data[6].rgb, custom);
    fragColor = vec4((body * bodyCoverage + outer * outsideAlpha) / alpha, alpha);
}