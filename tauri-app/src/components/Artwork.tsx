import React, { useEffect, useRef, useState } from "react";
import { Music } from "lucide-react";

export interface ArtworkProps {
  url?: string | null;
  title?: string;
  sizeClass?: string;
  roundedClass?: string;
  className?: string;
  showVinylAccent?: boolean;
}

export const Artwork: React.FC<ArtworkProps> = ({
  url,
  title = "Track artwork",
  sizeClass = "w-12 h-12",
  roundedClass = "rounded-xl",
  className = "",
  showVinylAccent = false,
}) => {
  const imgRef = useRef<HTMLImageElement | null>(null);
  const [loadedUrl, setLoadedUrl] = useState<string | null>(null);
  const [failedUrl, setFailedUrl] = useState<string | null>(null);

  const cleanUrl = url?.trim() || null;
  const isLoaded = Boolean(cleanUrl) && loadedUrl === cleanUrl;
  const isFailed = Boolean(cleanUrl) && failedUrl === cleanUrl;
  const showImage = Boolean(cleanUrl) && !isFailed;

  useEffect(() => {
    const img = imgRef.current;
    if (cleanUrl && img && img.complete && img.naturalWidth > 0) {
      setLoadedUrl(cleanUrl);
    }
  }, [cleanUrl]);

  return (
    <div
      className={`relative shrink-0 overflow-hidden border border-[var(--sf-border-subtle)] select-none ${sizeClass} ${roundedClass} ${className}`}
      style={{ background: "var(--sf-grad-artwork-fallback)" }}
    >
      {/* Subtle warm fallback */}
      {!isLoaded && (
        <div className="absolute inset-0 flex items-center justify-center">
          <Music
            className="h-[36%] w-[36%] text-[var(--sf-text-muted)] opacity-60"
            strokeWidth={1.6}
          />
        </div>
      )}

      {showImage && (
        <img
          ref={imgRef}
          key={cleanUrl}
          src={cleanUrl as string}
          alt={title}
          loading="eager"
          decoding="async"
          referrerPolicy="no-referrer"
          onLoad={() => setLoadedUrl(cleanUrl)}
          onError={() => setFailedUrl(cleanUrl)}
          className="relative h-full w-full object-cover"
        />
      )}

      {showVinylAccent && (
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 rounded-[inherit] ring-1 ring-inset ring-white/10"
        />
      )}
    </div>
  );
};
