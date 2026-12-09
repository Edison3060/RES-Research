import { useEffect, useRef, useState } from "react";

interface AnimatedNumberProps {
  value: number;
  durationMs?: number;
  className?: string;
}

function shouldSkipAnimation(): boolean {
  if (typeof window === "undefined") return true;
  if (typeof navigator !== "undefined" && /jsdom/i.test(navigator.userAgent)) return true;
  return window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
}

export default function AnimatedNumber({ value, durationMs = 350, className }: AnimatedNumberProps) {
  const skipOnInit = shouldSkipAnimation();
  const [display, setDisplay] = useState<number>(() => (skipOnInit ? value : 0));
  const currentRef = useRef<number>(skipOnInit ? value : 0);

  useEffect(() => {
    const startValue = currentRef.current;
    if (shouldSkipAnimation() || startValue === value) {
      currentRef.current = value;
      setDisplay(value);
      return;
    }

    let frameId = 0;
    const startTime = performance.now();

    const tick = (now: number) => {
      const progress = Math.min(1, (now - startTime) / durationMs);
      const eased = 1 - Math.pow(1 - progress, 3);
      const next = Math.round(startValue + (value - startValue) * eased);
      currentRef.current = next;
      setDisplay(next);
      if (progress < 1) {
        frameId = requestAnimationFrame(tick);
      }
    };

    frameId = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frameId);
  }, [value, durationMs]);

  return <span className={className}>{display}</span>;
}
