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

  if (url && !failed) {
    return (
      <img
        src={url}
        alt={title}
        onError={() => setFailed(true)}
        className={`${className} object-cover bg-[#1B202E] shrink-0 select-none`}
        loading="lazy"
      />
    );
  }

  let hash = 0;
  for (let i = 0; i < title.length; i++) {
    hash = (hash * 31 + title.charCodeAt(i)) | 0;
  }
  const hue = Math.abs(hash) % 360;
  return (
    <div
      className={`${className} shrink-0 flex items-center justify-center border border-[#1D2230]`}
      style={{
        background: `linear-gradient(135deg, hsl(${hue}, 45%, 28%), hsl(${(hue + 48) % 360}, 40%, 14%))`,
      }}
    >
      <Disc3 className="w-1/3 h-1/3 text-[#F4F6FA]/50" />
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
            ready ? "opacity-35" : "opacity-0"
          }`}
        />
        <div className="absolute inset-0 bg-gradient-to-b from-[#0B0D12]/65 via-[#0B0D12]/80 to-[#0B0D12]" />
      </div>
    );
  }
  return (
    <div className="absolute inset-0 pointer-events-none bg-gradient-to-b from-[#131722] via-[#0B0D12] to-[#0B0D12]" />
  );
}
