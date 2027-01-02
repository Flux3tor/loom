import {
  ArrowDown,
  ArrowUpRight,
  ArrowRightLeft,
  Bell,
  Clipboard,
  Link2,
  LockKeyhole,
  Monitor,
  Smartphone,
  Download,
  ShieldCheck,
  RefreshCw,
  Plus,
} from "lucide-react";

import { FaGithub as Github } from "react-icons/fa";

import ScrollReveal from "./components/ScrollReveal";
import ReleaseDownloads from "./components/ReleaseDownloads";

const repository = "https://github.com/Flux3tor/loom";

const features = [
  {
    name: "clip",
    description: "Clipboard sync",
    icon: Clipboard,
  },
  {
    name: "notify",
    description: "Notification mirroring",
    icon: Bell,
  },
];

const steps = [
  {
    title: "Install loom.",
    description:
      "Download the Android APK and set up loom on your Mac.",
    icon: Download,
  },
  {
    title: "Pair your devices.",
    description:
      "On the same trusted local network, select your device and approve the pairing request.",
    icon: ShieldCheck,
  },
  {
    title: "Stay in sync.",
    description:
      "Share clipboard text and see your Android notifications on your Mac.",
    icon: RefreshCw,
  },
];

const faqs = [
  {
    question: "What is loom?",
    answer:
      "loom is an open-source companion app designed to connect Android and macOS through clipboard synchronization and notification mirroring.",
  },
  {
    question: "Do I need an account?",
    answer:
      "No. loom is designed around direct connections between your own devices, without requiring a cloud account.",
  },
  {
    question: "How do I download loom?",
    answer:
      "Find the v1 packages in the download section or on GitHub Releases. The Mac preview is for testing and is not notarized.",
  },
  {
    question: "Which platforms does loom support?",
    answer:
      "Android 8.0 or later and macOS 14 or later. The downloadable Mac preview is built for Apple Silicon. You can also build locally from source.",
  },
  {
    question: "Why does clipboard sync stop when Android is in the background?",
    answer:
      "Android restricts background clipboard access. Select text in another app and choose Send to Mac from the selection menu, or open loom.",
  },
  {
    question: "Can I mirror Mac notifications to Android?",
    answer:
      "Not in v1. notify. mirrors Android notifications to your Mac, and requires Android notification access.",
  },
  {
    question: "Can I contribute?",
    answer:
      "Yes. You can explore the repository, report issues, suggest improvements, and contribute on GitHub.",
  },
];

function DevicePreview({
  platform,
}: {
  platform: "Android" | "macOS";
}) {
  const isAndroid = platform === "Android";
  const PlatformIcon = isAndroid ? Smartphone : Monitor;

  return (
    <div
      className={`device ${
        isAndroid ? "android-device" : "mac-device"
      }`}
    >
      <div className="device-header">
        <PlatformIcon size={20} />
        {platform}
      </div>

      <div className="device-content">
        <div className="device-brand-row">
          <div className="device-brand">loom.</div>

          {!isAndroid && <Link2 size={24} />}
        </div>

        <div className="connection-status">
          <span className="connected-dot" />
          Connected to {isAndroid ? "Mac" : "Android"}
        </div>

        {features.map(({ name, description, icon: Icon }) => (
          <div className="preview-row" key={name}>
            <Icon size={23} />

            <div className="preview-row-content">
              <strong>{name}</strong>
              <small>{description}</small>
            </div>

            <div className="preview-toggle" />
          </div>
        ))}
      </div>
    </div>
  );
}

export default function Home() {
  return (
    <>
      <ScrollReveal />

      <header className="navbar">
        <a href="#" className="logo">
          loom.
        </a>

        <nav>
          <a href="#features">Features</a>
          <a href="#download">Download</a>
          <a href="#privacy">Privacy</a>
          <a href="#faq">FAQ</a>

          <a
            href={repository}
            target="_blank"
            rel="noopener noreferrer"
            className="github-link"
          >
            <Github size={17} />
            GitHub
          </a>
        </nav>
      </header>

      <main>
        <section className="hero">
          <div className="hero-intro">
            <div className="announcement">
              <span className="status-dot" />
              loom v1
            </div>

            <h1>
              Your devices.
              <br />
              <span>In sync.</span>
            </h1>

            <p className="hero-description">
              An open-source companion that brings your Android
              and Mac together, without getting in your way.
            </p>

            <div className="hero-actions">
              <a
                href="#download"
                className="button primary"
              >
                <Download size={18} />
                Get loom
              </a>

              <a href="#features" className="button secondary">
                Explore features
              </a>
            </div>

            <a
              href="#preview"
              className="scroll-indicator"
              aria-label="Scroll to app preview"
            >
              <ArrowDown size={22} />
            </a>
          </div>

          <div
            className="showcase"
            id="preview"
            data-reveal
          >
            <div className="showcase-grid" />

            <DevicePreview platform="Android" />

            <div className="connection-line">
              <span />

              <div className="connection-icon">
                <ArrowRightLeft size={23} />
              </div>

              <span />
            </div>

            <DevicePreview platform="macOS" />

            <p className="showcase-caption">
              Interface concept
            </p>
          </div>
        </section>

        <section
          className="section features"
          id="features"
          data-reveal
        >
          <div className="info-heading">
            <h2>Less switching. More doing.</h2>

            <p>
              Two features to make your everyday workflow simpler.
            </p>
          </div>

          <div className="feature-grid">
            <article className="feature-card">
              <div className="feature-icon">
                <Clipboard size={26} />
              </div>

              <h3>clip.</h3>
              <h4>Copy here. Paste there.</h4>

              <p>
                Share clipboard text between Android and macOS.
                Use Send to Mac from the Android text-selection menu
                when background clipboard access is restricted.
              </p>
            </article>

            <article className="feature-card">
              <div className="feature-icon">
                <Bell size={26} />
              </div>

              <h3>notify.</h3>
              <h4>Stay connected. Stay focused.</h4>

              <p>
                Receive your Android notifications directly on
                your Mac, so you can stay focused on whatever
                you are working on.
              </p>
            </article>
          </div>

        </section>

        <section
          className="section how-it-works"
          id="how-it-works"
          data-reveal
        >
          <div className="info-heading">
            <h2>Getting connected.</h2>

            <p>
              Get connected in three simple steps.
            </p>
          </div>

          <div className="steps-grid">
            {steps.map(({ title, description, icon: Icon }) => (
              <article className="step-card" key={title}>
                <Icon size={28} />

                <h3>{title}</h3>

                <p>{description}</p>
              </article>
            ))}
          </div>
        </section>

        <section
          className="section privacy"
          id="privacy"
          data-reveal
        >
          <div className="privacy-panel">
            <div className="privacy-icon">
              <LockKeyhole size={30} />
            </div>

            <div className="privacy-content">
              <h2>Private by design.</h2>

              <p>
                Built around direct, encrypted connections between
                your devices. No cloud account required.
                Approve only devices you control on a trusted network.
              </p>
            </div>

            <a
              href={`${repository}/blob/main/README.md#security-and-privacy`}
              target="_blank"
              rel="noopener noreferrer"
              className="button secondary"
            >
              Privacy details
              <ArrowUpRight size={16} />
            </a>
          </div>
        </section>

        <ReleaseDownloads />

        <section
          className="section faq"
          id="faq"
          data-reveal
        >
          <div className="info-heading">
            <h2>Good to know.</h2>

            <p>
              A few things you might want to know about loom.
            </p>
          </div>

          <div className="faq-list">
            {faqs.map(({ question, answer }) => (
              <details className="faq-item" key={question}>
                <summary>
                  {question}
                  <Plus size={19} />
                </summary>

                <p>{answer}</p>
              </details>
            ))}
          </div>
        </section>

        <section className="section final-cta" data-reveal>
          <h2>Make your devices work together.</h2>

          <p>
            Get loom for Android and Mac, or explore the source on GitHub.
          </p>

          <a
            href="#download"
            className="button primary"
          >
            <Download size={18} />
            Get loom
          </a>
        </section>
      </main>

      <footer className="footer">
        <a href="#" className="logo">
          loom.
        </a>

        <nav className="footer-links">
          <a href="#features">Features</a>
          <a href="#download">Download</a>
          <a href="#how-it-works">How it works</a>
          <a href="#privacy">Privacy</a>
          <a href="#faq">FAQ</a>
        </nav>

        <div className="footer-credit">
          <p>
            Built by{" "}
            <a
              href="https://flux3tor.xyz"
              target="_blank"
              rel="noopener noreferrer"
            >
              Flux3tor
            </a>
          </p>

          <a
            href={repository}
            target="_blank"
            rel="noopener noreferrer"
            aria-label="GitHub repository"
            className="footer-github"
          >
            <Github size={18} />
          </a>
        </div>
      </footer>
    </>
  );
}
