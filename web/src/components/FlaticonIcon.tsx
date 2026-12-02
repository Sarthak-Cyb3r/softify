import { cn } from "@/lib/utils"

export type FlaticonName =
  | "home"
  | "search"
  | "library"
  | "equalizer"
  | "lyrics"
  | "play"
  | "pause"
  | "next"
  | "prev"
  | "shuffle"
  | "repeat"
  | "settings"
  | "heart"
  | "music"

export function FlaticonIcon({
  name,
  alt,
  className,
}: {
  name: FlaticonName
  alt: string
  className?: string
}) {
  return (
    <img
      src={`/icons/ic_${name}.png`}
      alt={alt}
      className={cn("size-5 shrink-0 object-contain dark:invert", className)}
      loading="lazy"
    />
  )
}

export function formatSeconds(sec: number): string {
  const s = Math.max(0, Math.floor(sec))
  const m = Math.floor(s / 60)
  const r = s % 60
  return `${m}:${r < 10 ? `0${r}` : r}`
}
