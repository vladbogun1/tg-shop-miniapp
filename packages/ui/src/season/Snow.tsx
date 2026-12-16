"use client";

/**
 * New Year 2027: snow over the page background — the site (instead of the sparks of SceneEmbers) and
 * the Mini App. One full-viewport canvas under the content; remove with the season
 * (tools/season/README.md).
 *
 * Same performance rules as the sparks (iOS lesson, site globals.css .scene): DPR ≤ 1.5, ≤ 30 fps on
 * touch screens, stopped while the tab is hidden, one still frame with prefers-reduced-motion, flakes
 * are pre-rendered sprites (no shadowBlur / paths per frame). `max` caps the flakes (the Mini App is
 * a webview on phones: fewer).
 */
import { useEffect, useRef } from "react";

type Env = { w: number; h: number; px: number; py: number; pointer: boolean; scroll: number };
type Paint = (t: number, dt: number) => void;

export function Snow({ max = 140, className }: { max?: number; className?: string }) {
  const ref = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    const cv = ref.current;
    const ctx = cv?.getContext("2d");
    if (!cv || !ctx) return;
    const still = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    const coarse = window.matchMedia("(pointer: coarse)").matches;
    const env: Env = { w: 0, h: 0, px: -9999, py: -9999, pointer: false, scroll: window.scrollY };
    let paint: Paint = () => {};
    const size = () => {
      const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
      const widthChanged = env.w !== window.innerWidth;
      env.w = window.innerWidth;
      env.h = window.innerHeight;
      cv.width = Math.round(env.w * dpr);
      cv.height = Math.round(env.h * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      // phones resize on every address-bar show/hide (height only): keep the flakes, do not restart the snowfall
      if (widthChanged) paint = snowfall(ctx, env, max);
    };
    size();

    let rt = 0;
    const onResize = () => {
      clearTimeout(rt);
      rt = window.setTimeout(() => {
        size();
        if (still) paint(8, 0);
      }, 150);
    };
    const onMove = (e: PointerEvent) => {
      if (e.pointerType !== "mouse") return;
      env.px = e.clientX;
      env.py = e.clientY;
      env.pointer = true;
    };
    const onLeave = () => (env.pointer = false);
    window.addEventListener("resize", onResize);
    window.addEventListener("pointermove", onMove, { passive: true });
    document.addEventListener("pointerleave", onLeave);

    let raf = 0;
    let last = 0;
    let t = 0;
    const minGap = coarse ? 1000 / 31 : 0;
    const tick = (now: number) => {
      raf = requestAnimationFrame(tick);
      if (now - last < minGap) return;
      const dt = last ? Math.min((now - last) / 1000, 0.05) : 0.016;
      last = now;
      t += dt;
      env.scroll = window.scrollY;
      paint(t, dt);
    };
    const vis = () => {
      cancelAnimationFrame(raf);
      last = 0;
      if (!document.hidden) raf = requestAnimationFrame(tick);
    };
    if (still) paint(8, 0);
    else {
      raf = requestAnimationFrame(tick);
      document.addEventListener("visibilitychange", vis);
    }
    return () => {
      cancelAnimationFrame(raf);
      clearTimeout(rt);
      document.removeEventListener("visibilitychange", vis);
      document.removeEventListener("pointerleave", onLeave);
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("resize", onResize);
    };
  }, [max]);

  return <canvas ref={ref} className={className} aria-hidden />;
}

/** A soft round flake (far ones) or a six-armed crystal (near ones), drawn once. */
function flakeSprite(crystal: boolean, size = 48) {
  const c = document.createElement("canvas");
  c.width = c.height = size;
  const g = c.getContext("2d")!;
  const m = size / 2;
  const grd = g.createRadialGradient(m, m, 0, m, m, m);
  grd.addColorStop(0, "rgba(255,255,255,1)");
  grd.addColorStop(crystal ? 0.12 : 0.3, "rgba(225,240,255,.85)");
  grd.addColorStop(1, "rgba(160,215,255,0)");
  g.fillStyle = grd;
  g.fillRect(0, 0, size, size);
  if (crystal) {
    g.strokeStyle = "rgba(235,246,255,.9)";
    g.lineWidth = size / 22;
    g.lineCap = "round";
    for (let i = 0; i < 6; i++) {
      const a = (i * Math.PI) / 3;
      const x = Math.cos(a);
      const y = Math.sin(a);
      g.beginPath();
      g.moveTo(m, m);
      g.lineTo(m + x * m * 0.8, m + y * m * 0.8);
      // the two little barbs on each arm
      const bx = m + x * m * 0.5;
      const by = m + y * m * 0.5;
      g.moveTo(bx, by);
      g.lineTo(bx + Math.cos(a + 0.7) * m * 0.22, by + Math.sin(a + 0.7) * m * 0.22);
      g.moveTo(bx, by);
      g.lineTo(bx + Math.cos(a - 0.7) * m * 0.22, by + Math.sin(a - 0.7) * m * 0.22);
      g.stroke();
    }
  }
  return c;
}

/** Flakes drifting down; nearer ones are bigger, faster, parallax with the scroll; the mouse blows
 *  them aside. Returns the per-frame painter for the current canvas size. */
function snowfall(ctx: CanvasRenderingContext2D, env: Env, max: number): Paint {
  const soft = flakeSprite(false);
  const crystal = flakeSprite(true);
  const n = Math.min(max, Math.round((env.w * env.h) / 10000));
  type F = { x: number; y: number; vy: number; r: number; seed: number; depth: number; spin: number };
  const spawn = (fresh: boolean): F => {
    const depth = Math.random() ** 1.6; // mostly far, small flakes
    return {
      x: Math.random() * env.w,
      y: fresh ? Math.random() * env.h : -20,
      vy: 14 + depth * 38,
      r: 1.2 + depth * 3.6,
      seed: Math.random() * Math.PI * 2, // phase of the sway and spin
      depth,
      spin: (Math.random() - 0.5) * 0.8,
    };
  };
  const fs = Array.from({ length: n }, () => spawn(true));
  let lastScroll = env.scroll;
  return (t, dt) => {
    ctx.clearRect(0, 0, env.w, env.h);
    const ds = env.scroll - lastScroll;
    lastScroll = env.scroll;
    for (let i = 0; i < fs.length; i++) {
      let f = fs[i];
      f.y += f.vy * dt - ds * (0.1 + f.depth * 0.3);
      f.x += Math.sin(t * 0.6 + f.seed) * (8 + f.depth * 16) * dt + Math.sin(t * 0.11) * 10 * dt;
      if (env.pointer) blow(f, env, dt);
      if (f.y > env.h + 20 || f.x < -30 || f.x > env.w + 30) f = fs[i] = spawn(false);
      const near = f.depth > 0.55;
      const s = f.r * (near ? 4.2 : 3.2);
      ctx.globalAlpha = 0.35 + f.depth * 0.5;
      if (near) {
        ctx.save();
        ctx.translate(f.x, f.y);
        ctx.rotate(t * f.spin + f.seed);
        ctx.drawImage(crystal, -s / 2, -s / 2, s, s);
        ctx.restore();
      } else ctx.drawImage(soft, f.x - s / 2, f.y - s / 2, s, s);
    }
    ctx.globalAlpha = 1;
  };
}

function blow(f: { x: number; y: number }, env: Env, dt: number) {
  const dx = f.x - env.px;
  const dy = f.y - env.py;
  const d2 = dx * dx + dy * dy;
  if (d2 >= 20000) return;
  const k = (1 - d2 / 20000) * 170 * dt;
  const d = Math.sqrt(d2) || 1;
  f.x += (dx / d) * k;
  f.y += (dy / d) * k;
}
