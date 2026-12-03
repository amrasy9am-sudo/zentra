import type { Metadata } from "next";
import "@fontsource/ibm-plex-sans/400.css";
import "@fontsource/ibm-plex-sans/500.css";
import "@fontsource/ibm-plex-sans/600.css";
import "@fontsource/ibm-plex-sans-condensed/500.css";
import "@fontsource/ibm-plex-sans-condensed/600.css";
import "./globals.css";

export const metadata: Metadata = {
  metadataBase: new URL("https://zentra-hr.vercel.app"),
  title: { default: "ZENTRA — Workforce & Payroll OS", template: "%s · ZENTRA" },
  description:
    "Payroll and HR for Malaysian SMEs. EPF, SOCSO, EIS, SKBBK and PCB computed and explained line by line, with leave, attendance and an HR helpdesk.",
  openGraph: {
    title: "ZENTRA — Payroll that shows its working",
    description:
      "Live demo of a payroll and HR system for Malaysian SMEs: EPF, SOCSO, EIS, SKBBK and PCB explained step by step. Sign in as HR admin, manager or employee, no sign-up.",
    url: "https://zentra-hr.vercel.app",
    siteName: "ZENTRA",
    images: [{ url: "/zentra-preview-v2.png", width: 1200, height: 627, alt: "The ZENTRA HR overview: headcount, employer cost, payroll flags, leave approvals and the day's inbox" }],
    type: "website",
  },
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
