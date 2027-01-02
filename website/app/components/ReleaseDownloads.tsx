"use client";

import { ArrowUpRight, Download, Monitor, Smartphone } from "lucide-react";
import { useEffect, useState } from "react";

const repository = "https://github.com/Flux3tor/loom";
const releases = `${repository}/releases`;
const tag = "v1";
const filenames = {
  android: "loom-android-v1.apk",
  mac: "loom-macos-v1-arm64.dmg",
  preview: "loom-macos-v1-arm64-unnotarized-preview.zip",
} as const;

function assetUrl(name: string) {
  return `${releases}/download/${tag}/${name}`;
}

function getAssetNames(value: unknown): string[] {
  if (typeof value !== "object" || value === null) return [];
  const release = value as { tag_name?: unknown; draft?: unknown; assets?: unknown };
  if (release.tag_name !== tag || release.draft || !Array.isArray(release.assets)) {
    return [];
  }

  return release.assets.flatMap((asset: unknown) => {
    if (typeof asset !== "object" || asset === null) return [];
    const name = (asset as { name?: unknown }).name;
    return typeof name === "string" ? [name] : [];
  });
}

export default function ReleaseDownloads() {
  const [assets, setAssets] = useState<string[]>([]);

  useEffect(() => {
    const controller = new AbortController();

    async function loadRelease() {
      try {
        const response = await fetch(
          "https://api.github.com/repos/Flux3tor/loom/releases/tags/v1",
          { signal: controller.signal, credentials: "omit" }
        );
        if (!response.ok) return;
        const data: unknown = await response.json();
        if (!controller.signal.aborted) setAssets(getAssetNames(data));
      } catch {
        // The GitHub releases page remains available if asset lookup fails.
      }
    }

    void loadRelease();
    return () => controller.abort();
  }, []);

  const hasAndroid = assets.includes(filenames.android);
  const hasMac = assets.includes(filenames.mac);
  const hasPreview = assets.includes(filenames.preview);
  const macFile = hasMac ? filenames.mac : hasPreview ? filenames.preview : null;

  return (
    <section className="section downloads" id="download" data-reveal>
      <div className="info-heading">
        <h2>Get loom.</h2>
        <p>Install v1 on your Android and Mac.</p>
      </div>

      <div className="download-grid">
        <article className="download-card">
          <div className="download-platform">
            <div className="feature-icon"><Smartphone size={26} /></div>
            <div>
              <h3>Android</h3>
              <p>Android 8.0 or later</p>
            </div>
          </div>
          <p>Install the signed APK directly from GitHub.</p>
          <div className="download-actions">
            <a
              className="button primary"
              href={hasAndroid ? assetUrl(filenames.android) : releases}
            >
              {hasAndroid ? <Download size={18} /> : <ArrowUpRight size={18} />}
              {hasAndroid ? "Download APK" : "View releases"}
            </a>
            {hasAndroid && assets.includes(`${filenames.android}.sha256`) && (
              <a className="download-checksum" href={assetUrl(`${filenames.android}.sha256`)}>
                SHA-256
              </a>
            )}
          </div>
        </article>

        <article className="download-card">
          <div className="download-platform">
            <div className="feature-icon"><Monitor size={26} /></div>
            <div>
              <h3>macOS</h3>
              <p>macOS 14+ · Apple Silicon download</p>
            </div>
          </div>
          <p>
            {hasMac
              ? "Download the Mac installer."
              : "The Mac preview is not notarized and may be blocked by Gatekeeper. Build from source for local testing."}
          </p>
          <div className="download-actions">
            {macFile ? (
              <a className="button primary" href={assetUrl(macFile)}>
                <Download size={18} />
                {hasMac ? "Download DMG" : "Download preview"}
              </a>
            ) : (
              <a className="button primary" href={releases}>
                <ArrowUpRight size={18} /> View releases
              </a>
            )}
            <a className="button secondary" href={`${repository}/blob/main/README.md#macos`}>
              Build from source
            </a>
            {macFile && assets.includes(`${macFile}.sha256`) && (
              <a className="download-checksum" href={assetUrl(`${macFile}.sha256`)}>
                SHA-256
              </a>
            )}
          </div>
        </article>
      </div>
      <a className="all-releases" href={releases}>
        All releases and release notes <ArrowUpRight size={15} />
      </a>
    </section>
  );
}
