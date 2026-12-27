"use client";

import React, { useState } from "react";
import { ADMISSION_PROGRAMS } from "@/lib/data";
import { Bot, Send, CheckCircle2, AlertCircle, Sparkles } from "lucide-react";

interface ChatMessage {
  role: "assistant" | "user";
  text: string;
}

export default function AdmissionAssistantModule() {
  const [messages, setMessages] = useState<ChatMessage[]>([
    {
      role: "assistant",
      text: "Hello! I'm the PathForge AI Admission Assistant. Ask me about B.Tech AI & ML, Data Science, MCA Cloud & AI, fees, cutoffs, or merit scholarships!",
    },
  ]);
  const [input, setInput] = useState("");
  const [loadingChat, setLoadingChat] = useState(false);

  // Eligibility checker state
  const [programId, setProgramId] = useState(ADMISSION_PROGRAMS[0].id);
  const [percentage, setPercentage] = useState(84);
  const [entrancePercentile, setEntrancePercentile] = useState(86);
  const [eligibilityResult, setEligibilityResult] = useState<{
    eligible: boolean;
    scholarship: string;
    summary: string;
    alternatives: string[];
  } | null>(null);
  const [checking, setChecking] = useState(false);

  const sendMessage = async (textToSend?: string) => {
    const q = (textToSend ?? input).trim();
    if (!q) return;
    setMessages((prev) => [...prev, { role: "user", text: q }]);
    setInput("");
    setLoadingChat(true);

    try {
      const res = await fetch("/api/admissions", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ message: q }),
      });
      const data = await res.json();
      setMessages((prev) => [
        ...prev,
        { role: "assistant", text: data.reply || "Sorry, I couldn't process that right now." },
      ]);
    } catch {
      setMessages((prev) => [
        ...prev,
        { role: "assistant", text: "Connection error. Please try again." },
      ]);
    } finally {
      setLoadingChat(false);
    }
  };

  const checkEligibility = async (e: React.FormEvent) => {
    e.preventDefault();
    setChecking(true);
    try {
      const res = await fetch("/api/admissions", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ programId, percentage, entrancePercentile }),
      });
      const data = await res.json();
      setEligibilityResult(data);
    } finally {
      setChecking(false);
    }
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">AI Admission Assistant</h1>
        <p className="text-sm text-slate-400 mt-1">
          24/7 AI admissions counselor for program discovery, instant eligibility screening, and scholarship estimation.
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* Chat Panel */}
        <div className="lg:col-span-7 rounded-2xl bg-slate-900/80 border border-slate-800 flex flex-col h-[540px]">
          <div className="px-5 py-4 border-b border-slate-800 flex items-center justify-between">
            <div className="flex items-center gap-2.5">
              <div className="w-8 h-8 rounded-xl bg-indigo-500/20 border border-indigo-500/30 flex items-center justify-center">
                <Bot className="w-4 h-4 text-indigo-400" />
              </div>
              <div>
                <div className="text-sm font-semibold text-white">Admissions Counselor AI</div>
                <div className="text-xs text-emerald-400">Online • Instant Responses</div>
              </div>
            </div>
          </div>

          <div className="flex-1 overflow-y-auto p-5 space-y-4">
            {messages.map((m, idx) => (
              <div
                key={idx}
                className={`flex ${m.role === "user" ? "justify-end" : "justify-start"}`}
              >
                <div
                  className={`max-w-[85%] rounded-2xl px-4 py-3 text-sm leading-relaxed ${
                    m.role === "user"
                      ? "bg-indigo-600 text-white"
                      : "bg-slate-800/90 text-slate-200 border border-slate-700/70"
                  }`}
                >
                  {m.text}
                </div>
              </div>
            ))}
            {loadingChat && (
              <div className="text-xs text-slate-400 animate-pulse">Counselor is typing...</div>
            )}
          </div>

          {/* Quick prompts */}
          <div className="px-5 pb-2 flex flex-wrap gap-2">
            {[
              "What scholarships are available?",
              "Compare tuition fees",
              "B.Tech AI & ML eligibility?",
              "Placement record?",
            ].map((prompt) => (
              <button
                key={prompt}
                onClick={() => sendMessage(prompt)}
                className="px-3 py-1 rounded-full bg-slate-800 hover:bg-slate-700 text-xs text-slate-300 transition cursor-pointer"
              >
                {prompt}
              </button>
            ))}
          </div>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              sendMessage();
            }}
            className="p-4 border-t border-slate-800 flex gap-2"
          >
            <input
              value={input}
              onChange={(e) => setInput(e.target.value)}
              placeholder="Ask about courses, fees, scholarships, or seats..."
              className="flex-1 px-4 py-2.5 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white placeholder:text-slate-500 focus:outline-none focus:border-indigo-500"
            />
            <button
              type="submit"
              disabled={loadingChat}
              className="px-4 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-medium flex items-center gap-1.5 cursor-pointer disabled:opacity-50"
            >
              <Send className="w-4 h-4" />
            </button>
          </form>
        </div>

        {/* Instant Eligibility & Scholarship Checker */}
        <div className="lg:col-span-5 space-y-5">
          <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
            <div className="flex items-center gap-2 mb-4">
              <Sparkles className="w-4 h-4 text-indigo-400" />
              <h2 className="text-base font-semibold text-white">
                Instant Eligibility & Scholarship Checker
              </h2>
            </div>

            <form onSubmit={checkEligibility} className="space-y-4">
              <div>
                <label className="text-xs text-slate-400">Select Program</label>
                <select
                  value={programId}
                  onChange={(e) => setProgramId(e.target.value)}
                  className="w-full mt-1 px-3 py-2.5 rounded-xl bg-slate-950 border border-slate-800 text-sm text-white"
                >
                  {ADMISSION_PROGRAMS.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.name}
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <div className="flex justify-between text-xs mb-1">
                  <span className="text-slate-400">Qualifying Exam Percentage</span>
                  <span className="text-white font-semibold">{percentage}%</span>
                </div>
                <input
                  type="range"
                  min={50}
                  max={100}
                  value={percentage}
                  onChange={(e) => setPercentage(Number(e.target.value))}
                  className="w-full accent-indigo-500"
                />
              </div>

              <div>
                <div className="flex justify-between text-xs mb-1">
                  <span className="text-slate-400">Entrance Exam Percentile</span>
                  <span className="text-white font-semibold">{entrancePercentile}th</span>
                </div>
                <input
                  type="range"
                  min={40}
                  max={100}
                  value={entrancePercentile}
                  onChange={(e) => setEntrancePercentile(Number(e.target.value))}
                  className="w-full accent-indigo-500"
                />
              </div>

              <button
                type="submit"
                disabled={checking}
                className="w-full py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-sm font-medium transition cursor-pointer"
              >
                {checking ? "Evaluating..." : "Check Eligibility & Scholarship"}
              </button>
            </form>

            {eligibilityResult && (
              <div
                className={`mt-4 rounded-xl p-4 border text-sm ${
                  eligibilityResult.eligible
                    ? "bg-emerald-500/10 border-emerald-500/30 text-emerald-200"
                    : "bg-amber-500/10 border-amber-500/30 text-amber-200"
                }`}
              >
                <div className="flex items-center gap-2 font-semibold mb-1">
                  {eligibilityResult.eligible ? (
                    <CheckCircle2 className="w-4 h-4 text-emerald-400" />
                  ) : (
                    <AlertCircle className="w-4 h-4 text-amber-400" />
                  )}
                  {eligibilityResult.eligible ? "Eligible for Direct Admission" : "Below Direct Cutoff"}
                </div>
                <p className="text-xs leading-relaxed opacity-90">{eligibilityResult.summary}</p>
              </div>
            )}
          </div>

          {/* Program Directory Cards */}
          <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
            <h3 className="text-sm font-semibold text-white mb-3">2026 Open Programs</h3>
            <div className="space-y-2.5">
              {ADMISSION_PROGRAMS.map((p) => (
                <div
                  key={p.id}
                  className="p-3 rounded-xl bg-slate-950/80 border border-slate-800/80 flex items-center justify-between gap-2"
                >
                  <div>
                    <div className="text-xs font-semibold text-white">{p.name}</div>
                    <div className="text-[11px] text-slate-400">
                      Cutoff: {p.minPercentage}% • {p.minEntrancePercentile}th %ile • {p.seats} seats
                    </div>
                  </div>
                  <div className="text-xs font-semibold text-indigo-400 whitespace-nowrap">
                    {p.annualFeeINR}
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
