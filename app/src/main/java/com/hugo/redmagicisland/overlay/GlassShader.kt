package com.hugo.redmagicisland.overlay

/**
 * Shader AGSL du thème « Verre » (API 33+, android.graphics.RuntimeShader).
 *
 * Il reçoit en entrée "content" = tout ce que la vue a dessiné (corps noir profond, textes, icônes,
 * liserés, ombre Canvas). Il ne s'applique QU'AU thème « Verre » : les thèmes « Noir Apple » et
 * « Néon » sont dessinés à 100 % au Canvas (noir opaque, liseré net, aucun RenderEffect).
 *
 * - Réfraction : près du bord, un seul échantillon est tiré vers l'intérieur (lentille).
 *   AUCUNE dispersion chromatique : un seul échantillon (pas de décalage R/B), donc aucune frange
 *   arc-en-ciel sur le bord bas (défaut constaté en v1.0.3).
 * - Fresnel discret + reflet du bord haut, voile directionnel très léger (sheen), grain fin.
 * - L'ombre portée est dessinée au Canvas sous la forme : le shader laisse passer tels quels les
 *   pixels hors de la forme (d > 0) pour ne pas l'effacer ni la doubler.
 *
 * ATTENTION : Android copie les uniformes au moment de RenderEffect.createRuntimeShaderEffect.
 * Après chaque changement d'uniforme, l'effet est recréé et réappliqué (IslandView.applyGlassEffect).
 */
const val GLASS_AGSL = """
uniform shader content;
uniform float2 center;
uniform float2 halfSize;
uniform float radius;
uniform float sheen;
uniform float grain;
uniform float band;
uniform float refract;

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
        // Hors forme : on laisse passer l'ombre douce et les bords anticrénelés du Canvas.
        return content.eval(coord);
    }

    float t = clamp(-d / max(band, 1.0), 0.0, 1.0);
    float2 n = float2(
        sdRound(p + float2(1.0, 0.0), halfSize, radius) - sdRound(p - float2(1.0, 0.0), halfSize, radius),
        sdRound(p + float2(0.0, 1.0), halfSize, radius) - sdRound(p - float2(0.0, 1.0), halfSize, radius)
    );
    n = n / max(length(n), 0.0001);

    // Lentille : déplacement vers l'intérieur, nul au centre, maximal dans la bande de bord.
    float lens = 1.0 - t;
    lens = lens * lens * (3.0 - 2.0 * lens);
    float2 disp = -n * lens * refract;

    // UN SEUL échantillon : réfraction sans dispersion chromatique (zéro frange arc-en-ciel).
    half4 col = content.eval(coord + disp);

    // Fresnel + lumière de courbure, surtout sur le bord haut.
    float fres = pow(1.0 - t, 3.0);
    float upper = clamp(0.55 - p.y / (2.0 * halfSize.y), 0.0, 1.0);
    float rim = fres * (0.05 + 0.22 * upper);
    col.rgb += half3(half(rim));

    // Voile directionnel très discret, uniquement vers le haut (pas de point blanc isolé).
    float sx = (p.x / (2.0 * halfSize.x) + 0.5) - sheen;
    float sheenBand = exp(-sx * sx * 22.0);
    float sp = sheenBand * 0.045 * upper;
    col.rgb += half3(half(sp));

    // Grain fin.
    float g = (hash21(floor(coord)) - 0.5) * grain * 0.03;
    col.rgb = clamp(col.rgb + half3(half(g)), half3(0.0), half3(1.0));

    // Intérieur toujours opaque (opacité >= 0,96) : rien de l'appli derrière n'est lisible.
    col.a = max(col.a, half(0.97));
    col.rgb = min(col.rgb, half3(col.a));
    float aa = smoothstep(0.0, 1.25, -d);
    col *= half(aa);
    return col;
}
"""
