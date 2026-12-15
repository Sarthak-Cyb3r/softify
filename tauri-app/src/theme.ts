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
  id: "warm-listening-room",
  name: "Warm Listening Room",
  colors: {
    bgBase: "#110F0E",
    bgElevated: "#181412",
    bgSurface: "#211C18",
    bgSurfaceHover: "#2B241F",
    bgAccentSoft: "rgba(231, 169, 119, 0.14)",
    borderSubtle: "#2D2621",
    borderStrong: "#3F352E",
    textPrimary: "#F5EFE8",
    textSecondary: "#B8ACA0",
    textMuted: "#82766B",
    accent: "#E7A977",
    accentHover: "#F0BA8E",
    accentContrast: "#14110F",
    success: "#86C5A3",
    danger: "#E06D63",
    surfaceSidebar: "#151210",
    surfacePlayerbar: "#161311",
    surfaceCard: "#1B1714",
    surfaceCardHover: "#241E1A",
    surfacePill: "#26201B",
    surfaceInput: "#14110F",
  },
  radii: {
    sm: "14px",
    md: "18px",
    lg: "22px",
    xl: "28px",
    pill: "9999px",
  },
  typography: {
    fontEditorial: '"Charter", "Bitstream Charter", "Iowan Old Style", "Georgia", serif',
    fontDisplay: '"Plus Jakarta Sans", "Inter", sans-serif',
    fontSans: '"Inter", -apple-system, sans-serif',
    fontMono: '"JetBrains Mono", monospace',
  },
  gradients: {
    hero: "linear-gradient(135deg, rgba(231, 169, 119, 0.12) 0%, rgba(33, 28, 24, 0.96) 55%, rgba(24, 20, 18, 1) 100%)",
    artist: "linear-gradient(135deg, #2B241F 0%, #1B1714 55%, #110F0E 100%)",
    artworkFallback: "linear-gradient(145deg, #2B241F 0%, #1C1714 55%, #14110F 100%)",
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
