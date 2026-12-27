import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "PathForge AI — Education & Career Intelligence Platform",
  description:
    "7-in-1 AI-Powered Education & Career Intelligence Platform built for SVC Buildathon 2026: Smart Student Management, AI Admissions, Performance Prediction, Resume Analyzer, Career Matching, Learning Paths, and Mock Interviews.",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="en" className="dark">
      <body className="antialiased min-h-screen bg-[#090d16] text-slate-100">
        {children}
      </body>
    </html>
  );
}
