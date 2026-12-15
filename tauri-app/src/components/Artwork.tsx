import React, { useEffect, useRef, useState } from "react";
import { Disc3 } from "lucide-react";

export function Artwork({
  url,
  title,
  className = "w-12 h-12 rounded-xl",
}: {
  url: string | null | undefined;
  title: string;
  className?: string;
}) {
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setFailed(false);
  }, [url]);

  if (url && !failed) {
    return (
      <img
        src={url}
        alt={title}
        onError={() => setFailed(true)}
        className={`${className} object-cover bg-[var(--sf-bg-surface)] shrink-0 select-none`}
        loading="lazy"
      />
    );
  }

  let hash = 0;
  for (let i = 0; i < title.length; i++) {
    hash = (hash * 31 + title.charCodeAt(i)) | 0;
  }
  const hue = 18 + (Math.abs(hash) % 28);
  return (
    <div
      className={`${className} shrink-0 flex items-center justify-center border border-[var(--sf-border-subtle)]`}
      style={{
        background: `linear-gradient(135deg, hsl(${hue}, 34%, 24%), hsl(${(hue + 18) % 360}, 28%, 13%))`,
      }}
    >
      <Disc3 className="w-1/3 h-1/3 text-[var(--sf-text-primary)]/45" />
    </div>
  );
}

export function ArtworkBackdrop({
  url,
  reduceEffects,
}: {
  url: string | null | undefined;
  title?: string;
  reduceEffects: boolean;
}) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    setReady(false);
    if (reduceEffects || !url) return;
    let cancelled = false;
    const img = new Image();
    img.crossOrigin = "anonymous";
    img.onload = () => {
      if (cancelled || !canvasRef.current) return;
      const ctx = canvasRef.current.getContext("2d");
      if (!ctx) return;
      ctx.clearRect(0, 0, 32, 32);
      ctx.filter = "blur(4px)";
      ctx.drawImage(img, -4, -4, 40, 40);
      setReady(true);
    };
    img.src = url;
    return () => {
      cancelled = true;
    };
  }, [url, reduceEffects]);

  if (!reduceEffects && url) {
    return (
      <div className="absolute inset-0 pointer-events-none overflow-hidden">
        <canvas
          ref={canvasRef}
          width={32}
          height={32}
          className={`w-full h-full object-cover transition-opacity duration-500 ${
            ready ? "opacity-30" : "opacity-0"
          }`}
        />
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(to bottom, rgba(16,14,13,0.68), rgba(16,14,13,0.86), var(--sf-bg-base))",
          }}
        />
      </div>
    );
  }
  return (
    <div
      className="absolute inset-0 pointer-events-none"
      style={{
        background:
          "linear-gradient(to bottom, var(--sf-bg-elevated), var(--sf-bg-base), var(--sf-bg-base))",
      }}
    />
  );
}
