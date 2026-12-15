package com.example.gl

import android.opengl.GLES30
import android.util.Log

object CineShaderPrograms {
    private const val TAG = "CineShaders"

    const val FULLSCREEN_VERTEX = """#version 300 es
layout(location = 0) in vec4 aPosition;
layout(location = 1) in vec2 aTexCoord;
uniform mat4 uTexMatrix;
out vec2 vTexCoord;
void main() {
    gl_Position = aPosition;
    vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
}
"""

    const val PASSTHROUGH_VERTEX = """#version 300 es
layout(location = 0) in vec4 aPosition;
layout(location = 1) in vec2 aTexCoord;
out vec2 vTexCoord;
void main() {
    gl_Position = aPosition;
    vTexCoord = aTexCoord;
}
"""

    /**
     * Pass 1: Converts Camera2 OES External Texture -> 2D RGBA8 with optional radial lens distortion correction.
     */
    const val OES_TO_2D_FRAGMENT = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 vTexCoord;
uniform samplerExternalOES uCameraTex;
uniform float uDistortion;
out vec4 fragColor;

void main() {
    vec2 uv = vTexCoord;
    if (abs(uDistortion) > 0.001) {
        vec2 centered = uv - 0.5;
        float r2 = dot(centered, centered);
        float factor = 1.0 + uDistortion * r2 * 1.4;
        uv = clamp(centered * factor + 0.5, 0.0, 1.0);
    }
    fragColor = texture(uCameraTex, uv);
}
"""

    /**
     * Pass 2: Real-time Foreground-Aware Portrait Bokeh Shader (16-tap Vogel golden-angle disk kernel).
     * Operates purely on the camera image + temporally-smoothed ML segmentation mask,
     * completely independent of LUT / Color Grading.
     */
    const val PORTRAIT_BOKEH_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vTexCoord;
uniform sampler2D uInputTex;
uniform sampler2D uMaskTex;
uniform vec2 uTexelSize;
uniform int uPortraitEnabled;
uniform float uBlurRadius;       // 0.0 .. 28.0 texels
uniform float uBokehAspect;      // 1.0 = circular, 1.85 = anamorphic oval
uniform float uSoftness;         // 0.0 = natural, 1.0 = creamy soft
out vec4 fragColor;

void main() {
    vec4 centerColor = texture(uInputTex, vTexCoord);
    if (uPortraitEnabled == 0 || uBlurRadius <= 0.15) {
        fragColor = centerColor;
        return;
    }

    // Mask texture uses upright image coordinates; flip Y if needed by caller matrix
    float centerMask = texture(uMaskTex, vec2(vTexCoord.x, 1.0 - vTexCoord.y)).r;
    float bgFactor = 1.0 - smoothstep(0.28, 0.72, centerMask);
    if (bgFactor <= 0.02) {
        fragColor = centerColor;
        return;
    }

    float effectiveRadius = uBlurRadius * bgFactor;
    vec3 accum = centerColor.rgb;
    float totalWeight = 1.0;

    // 16-tap Vogel disk spiral
    const float GOLDEN_ANGLE = 2.39996323;
    const int TAPS = 16;
    for (int i = 1; i <= TAPS; i++) {
        float fi = float(i);
        float r = sqrt(fi / float(TAPS)) * effectiveRadius;
        float theta = fi * GOLDEN_ANGLE;
        vec2 offset = vec2(cos(theta) / uBokehAspect, sin(theta)) * r * uTexelSize;
        vec2 sampleUv = clamp(vTexCoord + offset, 0.0, 1.0);

        vec3 sCol = texture(uInputTex, sampleUv).rgb;
        float sMask = texture(uMaskTex, vec2(sampleUv.x, 1.0 - sampleUv.y)).r;
        // Foreground protection: reject foreground samples from bleeding into background blur
        float bgSampleWeight = 1.0 - smoothstep(0.35, 0.75, sMask);
        // Highlight-preserving optical bokeh weighting
        float luma = dot(sCol, vec3(0.2126, 0.7152, 0.0722));
        float highlightBoost = 1.0 + smoothstep(0.65, 1.0, luma) * (1.2 + uSoftness);
        float w = mix(0.25, 1.0, bgSampleWeight) * highlightBoost;

        accum += sCol * w;
        totalWeight += w;
    }

    vec3 blurred = accum / totalWeight;
    vec3 finalRgb = mix(centerColor.rgb, blurred, bgFactor);
    fragColor = vec4(finalRgb, centerColor.a);
}
"""

    /**
     * Pass 3: 3D LUT + 13 Color Grading Controls + Lens Effects + Flat Profile Boost + Before/After Split.
     * Shared by both live Camera2 GL pipeline and Media3 Video Editor / Transformer Export.
     */
    const val GRADE_LUT_LENS_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vTexCoord;
uniform sampler2D uInputTex;
uniform sampler3D uLutTex;
uniform vec2 uTexelSize;

// LUT & Flat Profile
uniform int uLutEnabled;
uniform float uLutIntensity;
uniform float uFlatCurveMix;    // 0.0 = standard, 1.0 = software flat highlight rolloff assist

// 13 Color Grading Controls
uniform float uExposure;        // -2.0 .. +2.0
uniform float uContrast;        // 0.5 .. 1.6
uniform float uSaturation;      // 0.0 .. 2.0
uniform float uTemperature;     // -1.0 .. +1.0
uniform float uTint;            // -1.0 .. +1.0
uniform float uHighlights;      // -1.0 .. +1.0
uniform float uShadows;         // -1.0 .. +1.0
uniform float uWhites;          // -1.0 .. +1.0
uniform float uBlacks;          // -1.0 .. +1.0
uniform float uVibrance;        // -1.0 .. +1.0
uniform float uSharpness;       // 0.0 .. 1.0
uniform float uFade;            // 0.0 .. 0.4
uniform float uVignette;        // 0.0 .. 1.0

// Lens Effects
uniform int uAnamorphicEnabled;
uniform float uAnamorphicIntensity;
uniform float uFilmGrain;
uniform float uHalation;
uniform float uChromaticAberration;
uniform float uTimeSec;

// Before/After Compare (1.0 = full graded, 0.0..0.99 = split X position)
uniform float uCompareSplit;
uniform int uBypassAll;

out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 applyGrading(vec3 col, vec2 uv) {
    // 1. Chromatic aberration (subtle lens edge fringing)
    if (uChromaticAberration > 0.01) {
        vec2 dir = (uv - 0.5) * uChromaticAberration * 0.009;
        float rC = texture(uInputTex, clamp(uv + dir, 0.0, 1.0)).r;
        float bC = texture(uInputTex, clamp(uv - dir, 0.0, 1.0)).b;
        col = vec3(rC, col.g, bC);
    }

    // 2. Sharpness (3x3 unsharp mask)
    if (uSharpness > 0.01) {
        vec3 n = texture(uInputTex, clamp(uv + vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb;
        vec3 s = texture(uInputTex, clamp(uv - vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb;
        vec3 e = texture(uInputTex, clamp(uv + vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
        vec3 w = texture(uInputTex, clamp(uv - vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
        vec3 blur = (n + s + e + w) * 0.25;
        col = clamp(col + (col - blur) * (uSharpness * 1.4), 0.0, 1.0);
    }

    // Optional Flat/Log assist curve if device lacks hardware TonemapCurve
    if (uFlatCurveMix > 0.01) {
        vec3 flatCol = log(1.0 + 4.5 * col) / log(5.5);
        flatCol = 0.05 + flatCol * 0.90;
        col = mix(col, flatCol, uFlatCurveMix);
    }

    // 3. Exposure
    col *= pow(2.0, uExposure);

    // 4. Temperature & Tint
    col.r += uTemperature * 0.11 + uTint * 0.05;
    col.g -= uTint * 0.09;
    col.b -= uTemperature * 0.12 - uTint * 0.05;
    col = clamp(col, 0.0, 1.5);

    // 5. Shadows / Highlights / Blacks / Whites
    float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
    float shadowMask = pow(1.0 - clamp(luma, 0.0, 1.0), 2.0);
    float highMask = pow(clamp(luma, 0.0, 1.0), 2.0);
    float blackMask = pow(1.0 - clamp(luma * 1.8, 0.0, 1.0), 2.5);
    float whiteMask = pow(clamp((luma - 0.45) * 1.8, 0.0, 1.0), 2.0);

    col += col * (uShadows * 0.55 * shadowMask);
    col += (uHighlights * 0.35 * highMask);
    col += (uBlacks * 0.18 * blackMask);
    col += (uWhites * 0.22 * whiteMask);
    col = clamp(col, 0.0, 1.0);

    // 6. Contrast
    col = clamp((col - 0.5) * uContrast + 0.5, 0.0, 1.0);

    // 7. Vibrance (protects already saturated pixels / skin tones)
    float maxC = max(col.r, max(col.g, col.b));
    float minC = min(col.r, min(col.g, col.b));
    float sat = maxC - minC;
    float luma2 = dot(col, vec3(0.2126, 0.7152, 0.0722));
    float vibFactor = uVibrance * (1.0 - sat);
    col = mix(vec3(luma2), col, clamp(1.0 + vibFactor, 0.0, 2.0));

    // 8. Saturation
    float luma3 = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = clamp(mix(vec3(luma3), col, uSaturation), 0.0, 1.0);

    // 9. Fade (matte black floor lift)
    if (uFade > 0.001) {
        col = uFade + col * (1.0 - uFade * 0.7);
    }

    // 10. 3D LUT lookup (trilinear hardware interpolation)
    if (uLutEnabled == 1 && uLutIntensity > 0.005) {
        vec3 lutColor = texture(uLutTex, clamp(col, 0.0, 1.0)).rgb;
        col = mix(col, lutColor, uLutIntensity);
    }

    // 11. Subtle Halation (warm red-orange glow from bright speculars)
    if (uHalation > 0.01) {
        vec3 halo = vec3(0.0);
        vec2 stepUv = uTexelSize * 5.0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                vec3 sc = texture(uInputTex, clamp(uv + vec2(float(dx), float(dy)) * stepUv, 0.0, 1.0)).rgb;
                float sl = dot(sc, vec3(0.2126, 0.7152, 0.0722));
                halo += sc * smoothstep(0.75, 1.0, sl);
            }
        }
        halo /= 9.0;
        col += vec3(halo.r * 1.15, halo.g * 0.45, halo.b * 0.15) * (uHalation * 0.65);
    }

    // 12. Anamorphic Horizontal Streak Flare & Cinema Matte
    if (uAnamorphicEnabled == 1 && uAnamorphicIntensity > 0.01) {
        vec3 streak = vec3(0.0);
        for (int i = -4; i <= 4; i++) {
            vec2 suv = clamp(uv + vec2(float(i) * uTexelSize.x * 14.0, 0.0), 0.0, 1.0);
            vec3 sc = texture(uInputTex, suv).rgb;
            float bright = smoothstep(0.82, 1.0, dot(sc, vec3(0.2126, 0.7152, 0.0722)));
            streak += sc * bright;
        }
        streak /= 9.0;
        col += vec3(0.25, 0.55, 1.0) * dot(streak, vec3(0.333)) * (uAnamorphicIntensity * 0.55);
    }

    // 13. Film Grain
    if (uFilmGrain > 0.01) {
        float n = hash12(uv * vec2(1280.0, 720.0) + fract(uTimeSec * 17.37)) - 0.5;
        col = clamp(col + n * (uFilmGrain * 0.11), 0.0, 1.0);
    }

    // 14. Vignette
    if (uVignette > 0.005) {
        vec2 d = uv - 0.5;
        float dist = length(d) * 1.414;
        float vig = 1.0 - smoothstep(0.35, 1.15, dist) * (uVignette * 0.72);
        col *= vig;
    }

    // Optional subtle 2.39:1 Anamorphic letterbox matte when Anamorphic mode is enabled
    if (uAnamorphicEnabled == 1 && uAnamorphicIntensity > 0.25) {
        if (uv.y < 0.115 || uv.y > 0.885) {
            col *= 0.08;
        }
    }

    return clamp(col, 0.0, 1.0);
}

void main() {
    vec4 orig = texture(uInputTex, vTexCoord);
    if (uBypassAll == 1) {
        fragColor = orig;
        return;
    }

    if (uCompareSplit < 0.995 && vTexCoord.x > uCompareSplit) {
        // Right side shows original ungraded footage + thin divider line
        if (abs(vTexCoord.x - uCompareSplit) < 0.0025) {
            fragColor = vec4(1.0, 0.65, 0.14, 1.0);
        } else {
            fragColor = orig;
        }
        return;
    }

    vec3 graded = applyGrading(orig.rgb, vTexCoord);
    if (uCompareSplit < 0.995 && abs(vTexCoord.x - uCompareSplit) < 0.0025) {
        fragColor = vec4(1.0, 0.65, 0.14, 1.0);
    } else {
        fragColor = vec4(graded, orig.a);
    }
}
"""

    fun buildProgram(vertexSource: String, fragmentSource: String): Int {
        val vShader = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fShader = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vShader)
        GLES30.glAttachShader(program, fShader)
        GLES30.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            Log.e(TAG, "Program link error: ${GLES30.glGetProgramInfoLog(program)}")
            GLES30.glDeleteProgram(program)
            return 0
        }
        GLES30.glDeleteShader(vShader)
        GLES30.glDeleteShader(fShader)
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error ($type): ${GLES30.glGetShaderInfoLog(shader)}")
        }
        return shader
    }
}
