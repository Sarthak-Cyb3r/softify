import React from "react";

interface SoftifyLogoProps {
  size?: number;
  className?: string;
}

const BARS = [
  { x: 18, h: 12 },
  { x: 24, h: 20 },
  { x: 30, h: 28 },
  { x: 36, h: 38 },
  { x: 42, h: 48 },
  { x: 48, h: 60 },
  { x: 54, h: 52 },
  { x: 60, h: 42 },
  { x: 66, h: 32 },
  { x: 72, h: 22 },
  { x: 78, h: 12 },
];

export const SoftifyLogo: React.FC<SoftifyLogoProps> = ({
  size = 32,
  className = "",
}) => (
  <svg
    width={size}
    height={size}
    viewBox="0 0 100 100"
    fill="none"
    xmlns="http://www.w3.org/2000/svg"
    className={className}
    aria-label="Softify Logo"
  >
    <rect x="2" y="2" width="96" height="96" rx="22" fill="#050507" stroke="rgba(255,255,255,0.14)" strokeWidth="2" />
    {BARS.map((bar) => (
      <rect
        key={bar.x}
        x={bar.x}
        y={50 - bar.h / 2}
        width="3.6"
        height={bar.h}
        rx="1.8"
        fill="#FFFFFF"
      />
    ))}
  </svg>
);
