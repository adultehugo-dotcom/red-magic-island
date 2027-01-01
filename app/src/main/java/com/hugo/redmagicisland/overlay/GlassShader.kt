package com.hugo.redmagicisland.overlay

/**
 * Shader AGSL du verre liquide (API 33+, android.graphics.RuntimeShader).
 *
 * Il reçoit en entrée "content" = tout ce que la vue a dessiné (corps de verre, textes, icônes, liserés).
 * - Réfraction : près du bord, l'échantillon est tiré vers l'intérieur (effet lentille), avec une petite
 *   dispersion chromatique (R et B décalés le long de la normale).
 * - Fresnel + liseré spéculaire : le bord s'éclaircit, surtout en haut.
 * - Reflet directionnel : une bande lumineuse se déplace avec l'extension de l'île (uniform sheen).
 * - Grain fin : casse l'aspect plastique.
 * - Ombre douce : dessinée à l'extérieur de la forme, décalée vers le bas.
 * Aucun flou d'arrière-plan système n'est utilisé : le verre est entièrement dessiné par ce shader
 * (et par le rendu Canvas de secours).
 *
 * ATTENTION : Android copie les uniformes au moment de RenderEffect.createRuntimeShaderEffect.
 * Après chaque changement d'uniforme, l'effet doit être recréé et réappliqué (IslandView.applyGlassEffect).
 */
const val GLASS_AGSL = """
uniform shader content;
uniform float2 center;
uniform float2 halfSize;
uniform float radius;
uniform float sheen;
uniform float grain;
uniform float band;
uniform float shadow;

float sdRound(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += float2(dot(p, p + float2(45.32, 45.32)));
    return fract(p.x * p.y);
}

half4 main(float2 coord) {
    float2 p = coord - center;
    float d = sdRound(p, halfSize, radius);
    if (d > 0.0) {
        float2 ps = p - float2(0.0, shadow * 0.45);
        float ds = sdRound(ps, halfSize, radius);
        float a = 1.0 - smoothstep(0.0, max(shadow, 0.001), ds);
        a = a * a * 0.50;
        return half4(half(0.0), half(0.0), half(0.0), half(a));
    }

    float t = clamp(-d / max(band, 1.0), 0.0, 1.0);
    float2 n = float2(
        sdRound(p + float2(1.0, 0.0), halfSize, radius) - sdRound(p - float2(1.0, 0.0), halfSize, radius),
        sdRound(p + float2(0.0, 1.0), halfSize, radius) - sdRound(p - float2(0.0, 1.0), halfSize, radius)
    );
    n = n / max(length(n), 0.0001);

    // Lentille : déplacement vers l'intérieur, nul au centre, maximal dans la bande de bord
    float lens = 1.0 - t;
    lens = lens * lens * (3.0 - 2.0 * lens) * (1.0 - t);
    float2 disp = -n * lens * band * 0.55;

    // Dispersion chromatique le long de la normale
    float2 ca = float2(n.x * 0.5, n.y + 0.4);
    half4 cr = content.eval(coord + disp - ca * lens * 2.2);
    half4 cg = content.eval(coord + disp);
    half4 cb = content.eval(coord + disp + ca * lens * 2.2);
    half4 col = half4(cr.r, cg.g, cb.b, cg.a);

    // Fresnel + rim light, plus fort en haut
    float fres = pow(1.0 - t, 2.6);
    float top = clamp(0.55 - p.y / (2.0 * halfSize.y), 0.0, 1.0);
    float rim = fres * (0.20 + 0.62 * top);
    col.rgb += half3(half(rim));
    col.a = max(col.a, half(rim * 0.85));

    // Reflet directionnel qui suit le mouvement (sheen de -0.3 à 1.3)
    float sx = (p.x / (2.0 * halfSize.x) + 0.5) - sheen;
    float sheenBand = exp(-sx * sx * 26.0);
    float upper = clamp(0.55 - p.y / (2.0 * halfSize.y), 0.0, 1.0);
    float sp = sheenBand * 0.12 * (0.40 + 0.60 * upper);
    col.rgb += half3(half(sp));
    col.a = max(col.a, half(sp));

    // Grain fin
    float g = (hash21(floor(coord)) - 0.5) * grain * 0.055;
    col.rgb += half3(half(g));

    // Anticrénelage du bord et alpha prémultiplié propre
    float aa = smoothstep(0.0, 1.25, -d);
    col *= half(aa);
    col.rgb = min(col.rgb, half3(col.a));
    return col;
}
"""
