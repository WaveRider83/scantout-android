#!/usr/bin/env python3
"""Fit hors app des 4 paramètres de calibration rotation-seule (P4.2 / P4.3).

Entrée  : un CSV produit par l'outil de capture de l'app (GyroCalibCapture, format
          `scantout-gyrocalib v1`) — lignes `Q` (quad mesuré, px image redressée) et `G`
          (échantillon gyroscope brut, repère capteur SensorManager, rad/s), toutes deux
          horodatées en `elapsedRealtimeNanos`.

Sortie  : les 4 paramètres (3 offsets d'Euler en degrés + 1 facteur d'échelle) au sens du
          modèle KOTLIN `ImuCalib` — c'est-à-dire appliqués dans le repère caméra brut, APRÈS
          `GyroProjector.deviceToRaw` —, le résidu de reprojection AVANT (identité) et APRÈS
          (paramètres fittés), et la ligne Kotlin prête à coller dans `ImuCalibration.byModel`.

Le pipeline reproduit ici est celui de l'app, fonction par fonction :
    gyro (repère capteur) → deviceToRaw(SENSOR_ORIENTATION) → ImuCalib(offsets, scale)
    → rawToUpright(rotDeg) → K·exp(−rv)·K⁻¹ → coins px image
Toute divergence (formule de Rodrigues, ordre des rotations, signes, focale) rend le fit faux :
c'est pour cela que `--selftest` vérifie le fit sur des données synthétiques dont on CONNAÎT les
paramètres. Lancer `--selftest` après toute modification de ce fichier.

Usage :
    python3 tools/gyro_calib/fit_gyro_calib.py capture.csv --model SM-S901B
    python3 tools/gyro_calib/fit_gyro_calib.py --selftest
"""

import argparse
import math
import sys

import numpy as np

# Doit rester synchronisé avec GyroProjector.FALLBACK_FOCAL_RATIO
FALLBACK_FOCAL_RATIO = 0.9
# Seuil de confiance par coin (DocFrame.conf) en dessous duquel un quad n'est pas une référence
DEFAULT_MIN_CONF = 0.6
# Fenêtre maximale entre deux quads appariés (le gyro n'est jamais extrapolé au-delà)
DEFAULT_MAX_PAIR_MS = 250.0


# --------------------------------------------------------------------------------------- modèle
def rodrigues(rv):
    """R = exp([rv]×) — exactement la formule de GyroProjector.expMap."""
    x, y, z = rv
    th2 = x * x + y * y + z * z
    th = math.sqrt(th2)
    if th < 1e-4:
        a = 1.0 - th2 / 6.0
        b = 0.5 - th2 / 24.0
    else:
        a = math.sin(th) / th
        b = (1.0 - math.cos(th)) / th2
    return np.array([
        [1 - b * (y * y + z * z), -a * z + b * x * y,      a * y + b * x * z],
        [a * z + b * x * y,       1 - b * (x * x + z * z), -a * x + b * y * z],
        [-a * y + b * x * z,      a * x + b * y * z,       1 - b * (x * x + y * y)],
    ])


def device_to_raw(rv, sensor_orientation_deg):
    """GyroProjector.deviceToRaw."""
    x1, y1, z1 = rv[0], -rv[1], -rv[2]
    r = math.radians(sensor_orientation_deg % 360.0)
    c, s = math.cos(r), math.sin(r)
    return np.array([c * x1 + s * y1, -s * x1 + c * y1, z1])


def raw_to_upright(rv, rotation_degrees):
    """GyroProjector.rawToUpright."""
    deg = rotation_degrees % 360
    if deg == 0:
        return rv.copy()
    r = math.radians(deg)
    c, s = math.cos(r), math.sin(r)
    return np.array([c * rv[0] - s * rv[1], s * rv[0] + c * rv[1], rv[2]])


def euler_matrix(off_x_deg, off_y_deg, off_z_deg):
    """ImuCalib.rotationMatrix : M = Rz·Ry·Rx."""
    ax, ay, az = (math.radians(v) for v in (off_x_deg, off_y_deg, off_z_deg))
    cx, sx = math.cos(ax), math.sin(ax)
    cy, sy = math.cos(ay), math.sin(ay)
    cz, sz = math.cos(az), math.sin(az)
    return np.array([
        [cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx],
        [sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx],
        [-sy,     cy * sx,                cy * cx],
    ])


def intrinsics(focal_ratio, rot_deg, w, h):
    """GyroProjector.focalPx + intrinsics (focale en px le long de l'axe x du capteur)."""
    sensor_width_px = h if rot_deg % 180 == 90 else w
    ratio = focal_ratio if focal_ratio > 0.05 else FALLBACK_FOCAL_RATIO
    f = ratio * sensor_width_px
    return f, f, w / 2.0, h / 2.0


def project(quad_px, rot_deg, w, h, focal_ratio, rv_upright):
    """GyroProjector.project : H = K·exp(−rv)·K⁻¹ sur 4 coins px."""
    fx, fy, cx, cy = intrinsics(focal_ratio, rot_deg, w, h)
    r = rodrigues(-np.asarray(rv_upright, dtype=float))
    out = np.empty(8)
    for i in range(4):
        xn = (quad_px[i * 2] - cx) / fx
        yn = (quad_px[i * 2 + 1] - cy) / fy
        v = r @ np.array([xn, yn, 1.0])
        if abs(v[2]) < 1e-6:
            return None
        out[i * 2] = fx * (v[0] / v[2]) + cx
        out[i * 2 + 1] = fy * (v[1] / v[2]) + cy
    return out


def apply_calib(rv_raw, params):
    """ImuCalib.apply : rv_cam = s · M(ox,oy,oz) · rv_raw."""
    ox, oy, oz, s = params
    return s * (euler_matrix(ox, oy, oz) @ np.asarray(rv_raw, dtype=float))


# ------------------------------------------------------------------------------------ capture
class Quad:
    __slots__ = ("ts", "rot_deg", "w", "h", "focal_ratio", "sensor_orientation", "pts", "conf")

    def __init__(self, ts, rot_deg, w, h, focal_ratio, sensor_orientation, pts, conf):
        self.ts = ts
        self.rot_deg = rot_deg
        self.w = w
        self.h = h
        self.focal_ratio = focal_ratio
        self.sensor_orientation = sensor_orientation
        self.pts = pts
        self.conf = conf


def parse_capture(path):
    quads, gyro, header = [], [], ""
    with open(path, "r", encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line:
                continue
            if line.startswith("#"):
                if "scantout-gyrocalib" not in header:
                    header = line
                continue
            parts = line.split(",")
            if parts[0] == "G" and len(parts) >= 5:
                gyro.append((int(parts[1]), float(parts[2]), float(parts[3]), float(parts[4])))
            elif parts[0] == "Q" and len(parts) >= 19:
                ts = int(parts[1])
                rot_deg, w, h = int(parts[2]), int(parts[3]), int(parts[4])
                focal_ratio, sensor_orientation = float(parts[5]), int(parts[6])
                pts = np.array([float(v) for v in parts[7:15]])
                conf = np.array([float(v) for v in parts[15:19]])
                quads.append(Quad(ts, rot_deg, w, h, focal_ratio, sensor_orientation, pts, conf))
    gyro.sort(key=lambda g: g[0])
    quads.sort(key=lambda q: q.ts)
    return header, quads, gyro


def integrate_gyro(gyro, t_from, t_to):
    """Rotation accumulée (repère capteur) entre deux instants, échantillon maintenu (ordre 0).

    Reproduit GyroIntegrator : chaque échantillon i pèse sur [ts_{i-1}, ts_i], donc une fenêtre
    partielle est intégrée au prorata. Aucune extrapolation au-delà du dernier échantillon.
    """
    cum = np.zeros(3)
    for i in range(1, len(gyro)):
        t_prev, t_cur = gyro[i - 1][0], gyro[i][0]
        if t_cur <= t_from:
            continue
        if t_prev >= t_to:
            break
        lo, hi = max(t_prev, t_from), min(t_cur, t_to)
        if hi <= lo:
            continue
        dt = (hi - lo) / 1e9
        cum += np.array(gyro[i][1:4]) * dt
    return cum


def build_pairs(quads, gyro, min_conf, max_pair_ms):
    pairs = []
    for a, b in zip(quads, quads[1:]):
        if a.conf.min() < min_conf or b.conf.min() < min_conf:
            continue
        dt_ms = (b.ts - a.ts) / 1e6
        if dt_ms <= 0 or dt_ms > max_pair_ms:
            continue
        if a.rot_deg != b.rot_deg or a.w != b.w or a.h != b.h:
            continue  # changement de géométrie : pas comparable
        rv_dev = integrate_gyro(gyro, a.ts, b.ts)
        if np.abs(rv_dev).max() < 1e-6:
            continue
        rv_raw = device_to_raw(rv_dev, a.sensor_orientation)
        # Garde de géométrie : si la projection en identité envoie un coin hors du plan image (un
        # modèle de rotation pure ne peut pas faire ça sur 250 ms), la paire vient d'un saut de
        # détection ou d'un demi-tour — elle polluerait le fit. On l'écarte.
        probe = project(a.pts, a.rot_deg, a.w, a.h, a.focal_ratio, raw_to_upright(rv_raw, a.rot_deg))
        if probe is None:
            continue
        lim = 4.0 * max(a.w, a.h)
        if np.abs(probe).max() > lim:
            continue
        pairs.append((a, b, rv_raw, float(min(a.conf.min(), b.conf.min()))))
    return pairs


def residuals(pairs, params, start=0, stop=None):
    """Résidus (px) par paire : coin prédit depuis A − coin mesuré sur B."""
    out = []
    for a, b, rv_raw, _w in pairs[start:stop]:
        rv_cam = apply_calib(rv_raw, params)
        rv_up = raw_to_upright(rv_cam, a.rot_deg)
        pred = project(a.pts, a.rot_deg, a.w, a.h, a.focal_ratio, rv_up)
        if pred is None:
            out.append(np.zeros(8))
            continue
        out.append(pred - b.pts)
    return np.array(out) if out else np.zeros((0, 8))


def rms_px(pairs, params):
    r = residuals(pairs, params)
    if r.size == 0:
        return float("nan")
    return float(np.sqrt((r ** 2).mean()))


def fit(pairs, p0=(0.0, 0.0, 0.0, 1.0), iters=40, verbose=False):
    """Gauss-Newton sur [ox, oy, oz, s] avec Jacobien numérique et pas adaptatif."""
    p = np.array(p0, dtype=float)
    steps = np.array([1e-3, 1e-3, 1e-3, 1e-4])  # degrés / unité de facteur d'échelle
    cost = rms_px(pairs, p)
    for it in range(iters):
        base = residuals(pairs, p)
        if base.size == 0:
            break
        jac = np.zeros((base.size, 4))
        for k in range(4):
            q = p.copy()
            q[k] += steps[k]
            jac[:, k] = ((base.ravel() - residuals(pairs, q).ravel()) / steps[k]) * -1.0
        # Résolution (JᵀJ + λI) δ = −Jᵀr, avec amortissement de Levenberg.
        jtj = jac.T @ jac
        jtr = jac.T @ base.ravel()
        lam = 1e-3
        improved = False
        for _ in range(12):
            try:
                delta = np.linalg.solve(jtj + lam * np.diag(np.diag(jtj) + 1e-9), -jtr)
            except np.linalg.LinAlgError:
                lam *= 10
                continue
            trial = p + delta
            trial_cost = rms_px(pairs, trial)
            if trial_cost < cost:
                p, cost = trial, trial_cost
                improved = True
                break
            lam *= 10
        if verbose:
            print("  it %2d  rms=%.3f px  params=%s" % (it, cost, np.round(p, 4)))
        if not improved or np.abs(delta).max() < 1e-7:
            break
    return p, cost


# ----------------------------------------------------------------------------------- synthèse
def make_synthetic(n_quads=60, true_params=(0.8, -0.5, 1.2, 1.03), seed=7,
                   noise_px=0.15, w=1440, h=1080, rot_deg=90, focal_ratio=0.92,
                   sensor_orientation=90, quad_step_ms=240, gyro_hz=50):
    """Génère une capture synthétique dont on connaît les paramètres (validation du fit).

    L'axe de temps est strictement croissant et couvert par le gyro : chaque intervalle entre
    deux quads (240 ms) est échantillonné à `gyro_hz`. Aucun trou, aucun recouvrement.
    """
    rng = np.random.default_rng(seed)
    quad0 = np.array([260.0, 300.0, 1180.0, 280.0, 1210.0, 820.0, 230.0, 850.0])
    quads, gyro = [], []
    t = 1_000_000_000
    dt_gyro_ns = int(1e9 / gyro_hz)
    n_gyro = int(round(quad_step_ms * 1e-3 * gyro_hz))
    quad = quad0.copy()
    conf = np.array([0.9, 0.9, 0.9, 0.9])
    for _ in range(n_quads):
        # trajectoire de shake : rotation 3D de quelques degrés sur l'intervalle
        omega = rng.normal(size=3)
        omega /= (np.linalg.norm(omega) + 1e-9)
        omega *= math.radians(rng.uniform(15.0, 45.0))  # rad/s
        t_start = t
        for _j in range(n_gyro):
            t += dt_gyro_ns
            gyro.append((t, float(omega[0]), float(omega[1]), float(omega[2])))
        # vérité terrain : le quad suivant est la projection du précédent par les VRAIS paramètres
        rv_dev = integrate_gyro(gyro, t_start, t)
        rv_raw = device_to_raw(rv_dev, sensor_orientation)
        rv_up = raw_to_upright(apply_calib(rv_raw, true_params), rot_deg)
        quads.append(Quad(t_start, rot_deg, w, h, focal_ratio, sensor_orientation, quad.copy(), conf.copy()))
        nxt = project(quad, rot_deg, w, h, focal_ratio, rv_up)
        quad = (nxt if nxt is not None else quad.copy()) + rng.normal(scale=noise_px, size=8)
    quads.append(Quad(t, rot_deg, w, h, focal_ratio, sensor_orientation, quad.copy(), conf.copy()))
    return quads, gyro


def kotlin_line(model, params):
    ox, oy, oz, s = params
    return ('        "%s" to ImuCalib(offXDeg = %.3ff, offYDeg = %.3ff, offZDeg = %.3ff, scale = %.4ff),'
            % (model, ox, oy, oz, s))


# ---------------------------------------------------------------------------------------- main
def run_selftest():
    true_params = (0.8, -0.5, 1.2, 1.03)
    quads, gyro = make_synthetic(true_params=true_params)
    pairs = build_pairs(quads, gyro, DEFAULT_MIN_CONF, DEFAULT_MAX_PAIR_MS)
    if len(pairs) < 10:
        print("SELFTEST ÉCHEC : %d paires seulement" % len(pairs))
        return 1
    before = rms_px(pairs, (0.0, 0.0, 0.0, 1.0))
    p, after = fit(pairs, verbose=False)
    err = np.abs(np.array(p) - np.array(true_params))
    print("paires exploitées      : %d" % len(pairs))
    print("paramètres vrais        : ox=%.3f oy=%.3f oz=%.3f s=%.4f" % true_params)
    print("paramètres fittés       : ox=%.3f oy=%.3f oz=%.3f s=%.4f" % tuple(p))
    print("erreur                  : %.4f / %.4f / %.4f deg, %.5f (scale)" % tuple(err))
    print("résidu RMS identité     : %.3f px" % before)
    print("résidu RMS calibré      : %.3f px  (bruit injecté ~0.15 px)" % after)
    # Tolérances : l'exactitude des paramètres est bornée par le bruit des quads (~0.15 px) ;
    # l'exigence utile est que le résidu descende au plancher de bruit et que les paramètres
    # restent dans la fraction de degré.
    ok = err[:3].max() < 0.15 and err[3] < 0.002 and after < before * 0.6
    print("SELFTEST %s" % ("OK" if ok else "ÉCHEC"))
    return 0 if ok else 1


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("capture", nargs="?", help="CSV de capture (scantout-gyrocalib v1)")
    ap.add_argument("--model", default=None, help="Build.MODEL de l'appareil capturé (ligne Kotlin)")
    ap.add_argument("--min-conf", type=float, default=DEFAULT_MIN_CONF)
    ap.add_argument("--max-pair-ms", type=float, default=DEFAULT_MAX_PAIR_MS)
    ap.add_argument("--selftest", action="store_true", help="valide le fit sur données synthétiques")
    ap.add_argument("--verbose", action="store_true")
    args = ap.parse_args(argv)

    if args.selftest:
        return run_selftest()
    if not args.capture:
        ap.error("capture ou --selftest requis")

    header, quads, gyro = parse_capture(args.capture)
    if header:
        print("en-tête : %s" % header)
    print("quads=%d gyro=%d" % (len(quads), len(gyro)))
    pairs = build_pairs(quads, gyro, args.min_conf, args.max_pair_ms)
    if len(pairs) < 10:
        print("ERREUR : %d paires exploitables (< 10) — capture trop courte, trop statique ou "
              "sans quads assez confiants." % len(pairs))
        return 2

    ident = (0.0, 0.0, 0.0, 1.0)
    before = rms_px(pairs, ident)
    p, after = fit(pairs, verbose=args.verbose)

    # Résidu par axe : un offset résiduel se voit sur un axe, un biais sur le module.
    def axis_rms(params):
        r = residuals(pairs, params)
        return np.sqrt((r ** 2).mean(axis=0)).reshape(4, 2).mean(axis=0) if r.size else np.zeros(2)

    print("\n%-22s %10s %10s" % ("résidu", "x (px)", "y (px)"))
    print("%-22s %10.3f %10.3f" % ("identité", *axis_rms(ident)))
    print("%-22s %10.3f %10.3f" % ("calibré", *axis_rms(p)))
    print("\npaires=%d  RMS identité=%.3f px → calibré=%.3f px (%+.1f %%)"
          % (len(pairs), before, after, 100.0 * (after - before) / max(before, 1e-9)))
    print("paramètres : offX=%.3f° offY=%.3f° offZ=%.3f° scale=%.5f" % tuple(p))
    print("\nligne Kotlin (ImuCalibration.byModel) :")
    print(kotlin_line(args.model or "<Build.MODEL>", p))
    if after >= before:
        print("\nATTENTION : le fit ne réduit pas le résidu — NE PAS intégrer ces constantes "
              "(capture trop courte, quads peu fiables, ou mouvement trop faible).")
        return 3
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
