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
      "Get loom on your Android device and Mac. No account required.",
    icon: Download,
  },
  {
    title: "Pair your devices.",
    description:
      "Discover nearby devices and establish a trusted, encrypted connection.",
    icon: ShieldCheck,
  },
  {
    title: "Stay in sync.",
    description:
      "Keep your clipboard and notifications connected across both devices.",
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
    question: "Is loom available right now?",
    answer:
      "loom is currently under development. You can follow its progress and explore the source code on GitHub.",
  },
  {
    question: "Which platforms does loom support?",
    answer:
      "Development currently focuses on Android and macOS. Final system requirements will be published alongside the first release.",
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
              Currently in development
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
                href={repository}
                target="_blank"
                rel="noopener noreferrer"
                className="button primary"
              >
                <Github size={18} />
                View on GitHub
                <ArrowUpRight size={16} />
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
                Seamlessly transfer your clipboard between
                Android and macOS without sending yourself
                messages or opening another app.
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

          <p className="development-note">
            Clipboard synchronization and notification mirroring
            are currently under development.
          </p>
        </section>

        <section
          className="section how-it-works"
          id="how-it-works"
          data-reveal
        >
          <div className="info-heading">
            <h2>Getting connected.</h2>

            <p>
              The experience we&apos;re building, in three simple steps.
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
              </p>
            </div>

            <a
              href={repository}
              target="_blank"
              rel="noopener noreferrer"
              className="button secondary"
            >
              Explore source
              <ArrowUpRight size={16} />
            </a>
          </div>
        </section>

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
            Follow the development of loom on GitHub.
          </p>

          <a
            href={repository}
            target="_blank"
            rel="noopener noreferrer"
            className="button primary"
          >
            <Github size={18} />
            View on GitHub
            <ArrowUpRight size={16} />
          </a>
        </section>
      </main>

      <footer className="footer">
        <a href="#" className="logo">
          loom.
        </a>

        <nav className="footer-links">
          <a href="#features">Features</a>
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