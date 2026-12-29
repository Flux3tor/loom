import type { Metadata } from "next";
import { Geist, Geist_Mono } from "next/font/google";
import "./globals.css";

const geistSans = Geist({
  variable: "--font-geist-sans",
  subsets: ["latin"],
});

const geistMono = Geist_Mono({
  variable: "--font-geist-mono",
  subsets: ["latin"],
});

export const metadata: Metadata = {
  title: "loom. | Your devices, in sync.",
  description:
    "An open-source companion for seamless clipboard synchronization and notification mirroring between Android and macOS.",
  applicationName: "loom",
  keywords: [
    "loom",
    "Android",
    "macOS",
    "clipboard sync",
    "notification mirroring",
    "open source",
  ],
  openGraph: {
    type: "website",
    locale: "en_US",
    siteName: "loom",
  },
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html
      lang="en"
      className={`${geistSans.variable} ${geistMono.variable} h-full antialiased`}
    >
      <body className="min-h-full flex flex-col">{children}</body>
    </html>
  );
}
