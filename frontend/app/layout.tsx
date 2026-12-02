import type { Metadata } from "next";
import "@fontsource/ibm-plex-sans/400.css";
import "@fontsource/ibm-plex-sans/500.css";
import "@fontsource/ibm-plex-sans/600.css";
import "@fontsource/ibm-plex-sans-condensed/500.css";
import "@fontsource/ibm-plex-sans-condensed/600.css";
import "./globals.css";

export const metadata: Metadata = {
  title: { default: "ZENTRA — Workforce & Payroll OS", template: "%s · ZENTRA" },
  description:
    "Payroll and HR for Malaysian SMEs. EPF, SOCSO, EIS, SKBBK and PCB computed and explained line by line, with leave, attendance and an HR helpdesk.",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
