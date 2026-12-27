"use client";

import React, { useEffect, useState } from "react";
import { PerformancePredictionResult, Student } from "@/lib/types";
import {
  ResponsiveContainer,
  BarChart,
  Bar,
  XAxis,
  YAxis,
  Tooltip,
  AreaChart,
  Area,
  CartesianGrid,
} from "recharts";
import { Activity, ShieldCheck, AlertTriangle, Sparkles } from "lucide-react";

interface Props {
  student: Student;
}

export default function PerformancePredictionModule({ student }: Props) {
  const [gpa, setGpa] = useState(student.gpa);
  const [attendance, setAttendance] = useState(student.attendance);
  const [assignmentsCompleted, setAssignmentsCompleted] = useState(student.assignmentsCompleted);
  const [weeklyCodingHours, setWeeklyCodingHours] = useState(student.weeklyCodingHours);
  const [projectsCount, setProjectsCount] = useState(student.projectsCount);
  const [internshipsCount, setInternshipsCount] = useState(student.internshipsCount);
  const [result, setResult] = useState<PerformancePredictionResult | null>(null);

  useEffect(() => {
    setGpa(student.gpa);
    setAttendance(student.attendance);
    setAssignmentsCompleted(student.assignmentsCompleted);
    setWeeklyCodingHours(student.weeklyCodingHours);
    setProjectsCount(student.projectsCount);
    setInternshipsCount(student.internshipsCount);
  }, [student]);

  useEffect(() => {
    const controller = new AbortController();
    fetch("/api/performance", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      signal: controller.signal,
      body: JSON.stringify({
        gpa,
        attendance,
        assignmentsCompleted,
        weeklyCodingHours,
        projectsCount,
        internshipsCount,
        skillsCount: student.skills.length,
      }),
    })
      .then((r) => r.json())
      .then((data) => setResult(data))
      .catch(() => {});

    return () => controller.abort();
  }, [
    gpa,
    attendance,
    assignmentsCompleted,
    weeklyCodingHours,
    projectsCount,
    internshipsCount,
    student.skills.length,
  ]);

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">Student Performance Prediction</h1>
        <p className="text-sm text-slate-400 mt-1">
          Interactive ML simulator predicting final CGPA, placement readiness, and intervention risk for{" "}
          <span className="text-indigo-400 font-medium">{student.name}</span>.
        </p>
      </div>

      {/* Top Prediction Cards */}
      {result && (
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
          <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
            <div className="text-xs uppercase text-slate-400 font-medium">Predicted Final CGPA</div>
            <div className="text-3xl font-bold text-white mt-2">{result.predictedFinalGpa} / 10</div>
            <div className="text-xs text-sky-400 mt-1">Anchored on current {gpa.toFixed(1)} CGPA</div>
          </div>
          <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
            <div className="text-xs uppercase text-slate-400 font-medium">Placement Readiness</div>
            <div className="text-3xl font-bold text-indigo-400 mt-2">{result.placementReadiness}%</div>
            <div className="text-xs text-slate-400 mt-1">Tier: {result.tier}</div>
          </div>
          <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
            <div className="text-xs uppercase text-slate-400 font-medium">Academic & Placement Risk</div>
            <div className="flex items-center gap-2 mt-2">
              {result.riskLevel === "Low" ? (
                <ShieldCheck className="w-6 h-6 text-emerald-400" />
              ) : (
                <AlertTriangle className="w-6 h-6 text-amber-400" />
              )}
              <span
                className={`text-2xl font-bold ${
                  result.riskLevel === "Low"
                    ? "text-emerald-400"
                    : result.riskLevel === "Moderate"
                    ? "text-amber-400"
                    : "text-rose-400"
                }`}
              >
                {result.riskLevel} Risk
              </span>
            </div>
            <div className="text-xs text-slate-400 mt-1">Real-time weighted ML model</div>
          </div>
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* What-If Sliders */}
        <div className="lg:col-span-5 rounded-2xl bg-slate-900/80 border border-slate-800 p-5 space-y-4">
          <div className="flex items-center gap-2">
            <Activity className="w-4 h-4 text-indigo-400" />
            <h2 className="text-base font-semibold text-white">What-If Feature Simulator</h2>
          </div>

          {[
            { label: "Current CGPA", value: gpa, min: 4, max: 10, step: 0.1, set: setGpa, suffix: "" },
            { label: "Attendance", value: attendance, min: 40, max: 100, step: 1, set: setAttendance, suffix: "%" },
            {
              label: "Assignments Completed",
              value: assignmentsCompleted,
              min: 30,
              max: 100,
              step: 1,
              set: setAssignmentsCompleted,
              suffix: "%",
            },
            {
              label: "Weekly Coding Hours",
              value: weeklyCodingHours,
              min: 0,
              max: 25,
              step: 1,
              set: setWeeklyCodingHours,
              suffix: " hrs",
            },
            {
              label: "Portfolio Projects",
              value: projectsCount,
              min: 0,
              max: 6,
              step: 1,
              set: setProjectsCount,
              suffix: "",
            },
            {
              label: "Internships",
              value: internshipsCount,
              min: 0,
              max: 3,
              step: 1,
              set: setInternshipsCount,
              suffix: "",
            },
          ].map((ctrl) => (
            <div key={ctrl.label}>
              <div className="flex justify-between text-xs mb-1">
                <span className="text-slate-400">{ctrl.label}</span>
                <span className="font-semibold text-white">
                  {ctrl.value}
                  {ctrl.suffix}
                </span>
              </div>
              <input
                type="range"
                min={ctrl.min}
                max={ctrl.max}
                step={ctrl.step}
                value={ctrl.value}
                onChange={(e) => ctrl.set(Number(e.target.value))}
                className="w-full accent-indigo-500"
              />
            </div>
          ))}
        </div>

        {/* Charts */}
        <div className="lg:col-span-7 space-y-6">
          {result && (
            <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
              <h3 className="text-sm font-semibold text-white mb-4">
                Feature Score Breakdown (0–100)
              </h3>
              <div className="h-56">
                <ResponsiveContainer width="100%" height="100%">
                  <BarChart data={result.factors}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                    <XAxis dataKey="name" tick={{ fill: "#94a3b8", fontSize: 11 }} />
                    <YAxis domain={[0, 100]} tick={{ fill: "#94a3b8", fontSize: 11 }} />
                    <Tooltip
                      contentStyle={{
                        backgroundColor: "#0f172a",
                        borderColor: "#334155",
                        borderRadius: "12px",
                        fontSize: "12px",
                      }}
                    />
                    <Bar dataKey="score" fill="#6366f1" radius={[6, 6, 0, 0]} />
                  </BarChart>
                </ResponsiveContainer>
              </div>
            </div>
          )}

          <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
            <h3 className="text-sm font-semibold text-white mb-4">
              Semester Readiness Trajectory ({student.name})
            </h3>
            <div className="h-48">
              <ResponsiveContainer width="100%" height="100%">
                <AreaChart data={student.semesterHistory}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
                  <XAxis dataKey="semester" tick={{ fill: "#94a3b8", fontSize: 11 }} />
                  <YAxis domain={[0, 100]} tick={{ fill: "#94a3b8", fontSize: 11 }} />
                  <Tooltip
                    contentStyle={{
                      backgroundColor: "#0f172a",
                      borderColor: "#334155",
                      borderRadius: "12px",
                      fontSize: "12px",
                    }}
                  />
                  <Area
                    type="monotone"
                    dataKey="readiness"
                    stroke="#38bdf8"
                    fill="#38bdf8"
                    fillOpacity={0.2}
                  />
                </AreaChart>
              </ResponsiveContainer>
            </div>
          </div>
        </div>
      </div>

      {/* Recommendations */}
      {result && (
        <div className="rounded-2xl bg-slate-900/80 border border-slate-800 p-5">
          <div className="flex items-center gap-2 mb-3">
            <Sparkles className="w-4 h-4 text-indigo-400" />
            <h3 className="text-sm font-semibold text-white">AI Actionable Recommendations</h3>
          </div>
          <ul className="space-y-2 text-sm text-slate-300">
            {result.recommendations.map((rec, i) => (
              <li key={i} className="flex items-start gap-2">
                <span className="text-indigo-400 font-bold">•</span>
                <span>{rec}</span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
