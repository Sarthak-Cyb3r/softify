export interface SoftifySeasonalSlots {
  seasonId: string | null;
  seasonalAccent: string | null;
  bannerTint: string | null;
  badgeLabel: string | null;
}

export interface SoftifyTheme {
  id: string;
  name: string;
  colors: {
    bgBase: string;
    bgElevated: string;
    bgSurface: string;
    bgSurfaceHover: string;
    bgAccentSoft: string;
    borderSubtle: string;
    borderStrong: string;
    textPrimary: string;
    textSecondary: string;
    textMuted: string;
    accent: string;
    accentHover: string;
    accentContrast: string;
    success: string;
    danger: string;
    surfaceSidebar: string;
    surfacePlayerbar: string;
    surfaceCard: string;
    surfaceCardHover: string;
    surfacePill: string;
    surfaceInput: string;
  };
  radii: {
    sm: string;
    md: string;
    lg: string;
    xl: string;
    pill: string;
  };
  typography: {
    fontEditorial: string;
    fontDisplay: string;
    fontSans: string;
    fontMono: string;
  };
  gradients: {
    hero: string;
    artist: string;
    artworkFallback: string;
  };
  seasonalSlots: SoftifySeasonalSlots;
}

export const SOFTIFY_WARM_DARK: SoftifyTheme = {
  id: "obsidian-studio-dark",
  name: "Obsidian Studio Dark",
  colors: {
    bgBase: "#09090B",
    bgElevated: "#111114",
    bgSurface: "#18181C",
    bgSurfaceHover: "#222228",
    bgAccentSoft: "rgba(255, 255, 255, 0.10)",
    borderSubtle: "rgba(255, 255, 255, 0.08)",
    borderStrong: "rgba(255, 255, 255, 0.16)",
    textPrimary: "#FAFAFA",
    textSecondary: "#A1A1AA",
    textMuted: "#71717A",
    accent: "#FAFAFA",
    accentHover: "#E4E4E7",
    accentContrast: "#09090B",
    success: "#34D399",
    danger: "#F87171",
    surfaceSidebar: "#0C0C0F",
    surfacePlayerbar: "#111114",
    surfaceCard: "#111114",
    surfaceCardHover: "#18181C",
    surfacePill: "#18181C",
    surfaceInput: "#111114",
  },
  radii: {
    sm: "10px",
    md: "14px",
    lg: "18px",
    xl: "24px",
    pill: "9999px",
  },
  typography: {
    fontEditorial: '"Plus Jakarta Sans", "Inter", sans-serif',
    fontDisplay: '"Plus Jakarta Sans", "Inter", sans-serif',
    fontSans: '"Inter", -apple-system, sans-serif',
    fontMono: '"JetBrains Mono", monospace',
  },
  gradients: {
    hero: "linear-gradient(135deg, rgba(255, 255, 255, 0.04) 0%, rgba(17, 17, 20, 0.96) 55%, rgba(9, 9, 11, 1) 100%)",
    artist: "linear-gradient(135deg, #18181C 0%, #111114 55%, #09090B 100%)",
    artworkFallback: "linear-gradient(145deg, #18181C 0%, #111114 55%, #09090B 100%)",
  },
  seasonalSlots: {
    seasonId: null,
    seasonalAccent: null,
    bannerTint: null,
    badgeLabel: null,
  },
};

export function applySoftifyTheme(theme: SoftifyTheme = SOFTIFY_WARM_DARK): void {
  if (typeof document === "undefined") return;
  const root = document.documentElement;
  const { colors, radii, typography, gradients, seasonalSlots } = theme;

  const vars: Record<string, string> = {
    "--sf-bg-base": colors.bgBase,
    "--sf-bg-elevated": colors.bgElevated,
    "--sf-bg-surface": colors.bgSurface,
    "--sf-bg-surface-hover": colors.bgSurfaceHover,
    "--sf-bg-accent-soft": colors.bgAccentSoft,
    "--sf-border-subtle": colors.borderSubtle,
    "--sf-border-strong": colors.borderStrong,
    "--sf-text-primary": colors.textPrimary,
    "--sf-text-secondary": colors.textSecondary,
    "--sf-text-muted": colors.textMuted,
    "--sf-accent": seasonalSlots.seasonalAccent ?? colors.accent,
    "--sf-accent-hover": colors.accentHover,
    "--sf-accent-contrast": colors.accentContrast,
    "--sf-success": colors.success,
    "--sf-danger": colors.danger,
    "--sf-surface-sidebar": colors.surfaceSidebar,
    "--sf-surface-playerbar": colors.surfacePlayerbar,
    "--sf-surface-card": colors.surfaceCard,
    "--sf-surface-card-hover": colors.surfaceCardHover,
    "--sf-surface-pill": colors.surfacePill,
    "--sf-surface-input": colors.surfaceInput,
    "--sf-radius-sm": radii.sm,
    "--sf-radius-md": radii.md,
    "--sf-radius-lg": radii.lg,
    "--sf-radius-xl": radii.xl,
    "--sf-radius-pill": radii.pill,
    "--sf-font-editorial": typography.fontEditorial,
    "--sf-font-display": typography.fontDisplay,
    "--sf-font-sans": typography.fontSans,
    "--sf-font-mono": typography.fontMono,
    "--sf-grad-hero": gradients.hero,
    "--sf-grad-artist": gradients.artist,
    "--sf-grad-artwork-fallback": gradients.artworkFallback,
    "--sf-seasonal-tint": seasonalSlots.bannerTint ?? "transparent",
  };

  for (const [key, value] of Object.entries(vars)) {
    root.style.setProperty(key, value);
  }
}
