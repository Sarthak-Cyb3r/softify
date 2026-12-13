import React, { useState } from "react";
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
  title,
  reduceEffects,
}: {
  url: string | null | undefined;
  title: string;
  reduceEffects: boolean;
}) {
  if (!reduceEffects && url) {
    return (
      <div className="absolute inset-0 pointer-events-none overflow-hidden">
        <img
          src={url}
          alt=""
          className="w-full h-full object-cover opacity-35 blur-3xl animate-backdrop"
        />
        <div className="absolute inset-0 bg-gradient-to-b from-[#0B0D12]/70 via-[#0B0D12]/85 to-[#0B0D12]" />
      </div>
    );
  }
  return (
    <div className="absolute inset-0 pointer-events-none bg-gradient-to-b from-[#131722] via-[#0B0D12] to-[#0B0D12]" />
  );
}
