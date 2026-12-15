import React, { useEffect, useState } from "react";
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
  const [loaded, setLoaded] = useState(false);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setLoaded(false);
    setFailed(false);
  }, [url]);

  const showImage = Boolean(url) && !failed;

  return (
    <div
      className={`relative shrink-0 overflow-hidden border border-[var(--sf-border-subtle)] select-none ${sizeClass} ${roundedClass} ${className}`}
      style={{ background: "var(--sf-grad-artwork-fallback)" }}
    >
      {/* Subtle warm fallback */}
      <div
        className={`absolute inset-0 flex items-center justify-center transition-opacity duration-200 ${
          showImage && loaded ? "opacity-0" : "opacity-100"
        }`}
      >
        <Music className="h-[36%] w-[36%] text-[var(--sf-text-muted)] opacity-60" strokeWidth={1.6} />
      </div>

      {showImage && (
        <img
          key={url}
          src={url as string}
          alt={title}
          loading="lazy"
          decoding="async"
          onLoad={() => setLoaded(true)}
          onError={() => setFailed(true)}
          className={`h-full w-full object-cover transition-opacity duration-300 ${
            loaded ? "opacity-100 sf-artwork-fade" : "opacity-0"
          }`}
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
