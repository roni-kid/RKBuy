"use client";

import React, { useEffect, useState } from "react";
import { CAREER_ROLES } from "@/lib/data";
import { ResumeAnalysisResult, Student } from "@/lib/types";
import { FileText, Sparkles, CheckCircle2, XCircle, Upload } from "lucide-react";

interface Props {
  student: Student;
}

export default function ResumeAnalyzerModule({ student }: Props) {
  const [resumeText, setResumeText] = useState(student.resumeText);
  const [targetRole, setTargetRole] = useState(student.targetRole);
  const [analysis, setAnalysis] = useState<ResumeAnalysisResult | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    setResumeText(student.resumeText);
    setTargetRole(student.targetRole);
  }, [student]);

  const runAnalysis = async () => {
    if (!resumeText.trim()) return;
    setLoading(true);
    try {
      const res = await fetch("/api/resume", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ resumeText, targetRole }),
      });
      const data = await res.json();
      setAnalysis(data);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    runAnalysis();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [student.id]);

  const handleFileUpload = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === "string") {
        setResumeText(reader.result);
      }
    };
    reader.readAsText(file);
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">AI Resume Analyzer</h1>
        <p className="text-sm text-slate-400 mt-1">
          ATS compatibility scoring, skill-gap extraction, section audits, and impact-focused bullet rewrites.
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* Input Column */}
        <div className="lg:col-span-5 rounded-2xl bg-slate-900/80 border border-slate-800 p-5 space-y-4">
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2">
              <FileText className="w-4 h-4 text-indigo-400" />
              <h2 className="text-sm font-semibold text-white">Resume Input</h2>
            </div>
            <label className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-xs text-slate-200 cursor-pointer">
              <Upload className="w-3.5 h-3.5" />
              Upload .txt/.md
              <input type="file" accept=".txt,.md" onChange={handleFileUpload} className="hidden" />
            </label>
          </div>

          <div>
            <label className="text-xs text-slate-400">Target Role</label>
            <select
              value={targetRole}
              onChange={(e) => setTargetRole(e.target.value)}
              className="w-full mt-1 px-3 py-2 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
            >
              {CAREER_ROLES.map((r) => (
                <option key={r.id} value={r.title}>
                  {r.title}
                </option>
              ))}
            </select>
          </div>

          <textarea
            rows={14}
            value={resumeText}
            onChange={(e) => setResumeText(e.target.value)}
            placeholder="Paste your resume text here..."
            className="w-full p-3.5 rounded-xl bg-slate-950 border border-slate-800 text-xs text-slate-200 font-mono leading-relaxed focus:outline-none focus:border-indigo-500"
          />

          <button
            onClick={runAnalysis}
            disabled={loading}
            className="w-full py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-medium flex items-center justify-center gap-2 transition cursor-pointer disabled:opacity-50"
          >
            <Sparkles className="w-4 h-4" />
            {loading ? "Analyzing Resume..." : "Analyze Resume"}
          </button>
        </div>

        {/* Results Column */}
        <div className="lg:col-span-7 space-y-5">
          {analysis && (
            <>
              {/* Score Banner */}
              <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5 flex flex-col sm:flex-row sm:items-center gap-5">
                <div className="w-24 h-24 rounded-2xl bg-indigo-500/15 border border-indigo-500/30 flex flex-col items-center justify-center shrink-0">
                  <span className="text-3xl font-bold text-indigo-400">{analysis.atsScore}</span>
                  <span className="text-[11px] text-slate-400 uppercase">ATS Score</span>
                </div>
                <div className="space-y-1.5">
                  <div className="text-sm font-semibold text-white">
                    Executive Summary ({analysis.wordCount} words)
                  </div>
                  <p className="text-xs text-slate-300 leading-relaxed">{analysis.summary}</p>
                </div>
              </div>

              {/* Matched vs Missing Skills */}
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-4">
                  <div className="text-xs font-semibold text-emerald-400 uppercase mb-2.5">
                    Matched Role Skills ({analysis.matchedSkills.length})
                  </div>
                  <div className="flex flex-wrap gap-1.5">
                    {analysis.matchedSkills.length ? (
                      analysis.matchedSkills.map((s) => (
                        <span
                          key={s}
                          className="px-2.5 py-1 rounded-full text-xs bg-emerald-500/15 text-emerald-300 border border-emerald-500/25"
                        >
                          {s}
                        </span>
                      ))
                    ) : (
                      <span className="text-xs text-slate-500">No direct matches yet.</span>
                    )}
                  </div>
                </div>

                <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-4">
                  <div className="text-xs font-semibold text-amber-400 uppercase mb-2.5">
                    Missing Keywords ({analysis.missingSkills.length})
                  </div>
                  <div className="flex flex-wrap gap-1.5">
                    {analysis.missingSkills.length ? (
                      analysis.missingSkills.map((s) => (
                        <span
                          key={s}
                          className="px-2.5 py-1 rounded-full text-xs bg-amber-500/15 text-amber-300 border border-amber-500/25"
                        >
                          + {s}
                        </span>
                      ))
                    ) : (
                      <span className="text-xs text-emerald-400">All core skills covered!</span>
                    )}
                  </div>
                </div>
              </div>

              {/* Section Audit */}
              <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
                <h3 className="text-sm font-semibold text-white mb-3">Section-by-Section Audit</h3>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  {analysis.sectionAudit.map((sec) => (
                    <div
                      key={sec.section}
                      className="p-3 rounded-xl bg-slate-950/70 border border-slate-800/80 flex items-start gap-2.5"
                    >
                      {sec.present ? (
                        <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0 mt-0.5" />
                      ) : (
                        <XCircle className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
                      )}
                      <div>
                        <div className="text-xs font-semibold text-white">{sec.section}</div>
                        <div className="text-[11px] text-slate-400 mt-0.5">{sec.feedback}</div>
                      </div>
                    </div>
                  ))}
                </div>
              </div>

              {/* AI Bullet Rewrites */}
              <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
                <h3 className="text-sm font-semibold text-white mb-3">AI Impact Bullet Rewrites</h3>
                <div className="space-y-3">
                  {analysis.bulletRewrites.map((b, idx) => (
                    <div
                      key={idx}
                      className="p-3.5 rounded-xl bg-slate-950/80 border border-slate-800 space-y-1.5"
                    >
                      <div className="text-xs text-slate-400 line-through">{b.original}</div>
                      <div className="text-xs text-emerald-300 font-medium">{b.improved}</div>
                      <div className="text-[11px] text-indigo-400">{b.reason}</div>
                    </div>
                  ))}
                </div>
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
