"use client";

import React, { useState } from "react";
import { INITIAL_STUDENTS } from "@/lib/data";
import { Student } from "@/lib/types";
import StudentManagementModule from "./modules/StudentManagementModule";
import AdmissionAssistantModule from "./modules/AdmissionAssistantModule";
import PerformancePredictionModule from "./modules/PerformancePredictionModule";
import ResumeAnalyzerModule from "./modules/ResumeAnalyzerModule";
import CareerRecommendationModule from "./modules/CareerRecommendationModule";
import LearningPathModule from "./modules/LearningPathModule";
import InterviewPrepModule from "./modules/InterviewPrepModule";
import {
  Users,
  Bot,
  Activity,
  FileText,
  Compass,
  Map,
  MessageSquareCode,
  Sparkles,
  Menu,
  X,
} from "lucide-react";

const NAV_ITEMS = [
  { id: "students", label: "Smart Student Mgmt", icon: Users },
  { id: "admissions", label: "AI Admission Assistant", icon: Bot },
  { id: "performance", label: "Performance Prediction", icon: Activity },
  { id: "resume", label: "AI Resume Analyzer", icon: FileText },
  { id: "careers", label: "Career Recommendations", icon: Compass },
  { id: "learning", label: "Learning Path Generator", icon: Map },
  { id: "interview", label: "AI Interview Prep", icon: MessageSquareCode },
];

export default function PathForgeApp() {
  const [activeTab, setActiveTab] = useState("students");
  const [students, setStudents] = useState<Student[]>(INITIAL_STUDENTS);
  const [activeStudentId, setActiveStudentId] = useState<string>(INITIAL_STUDENTS[0].id);
  const [selectedCareerForPath, setSelectedCareerForPath] = useState<string | undefined>(undefined);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  const activeStudent = students.find((s) => s.id === activeStudentId) || students[0];

  const handleAddStudent = (newStudent: Student) => {
    setStudents((prev) => [newStudent, ...prev]);
  };

  const handleStartLearningPath = (roleTitle: string) => {
    setSelectedCareerForPath(roleTitle);
    setActiveTab("learning");
  };

  return (
    <div className="min-h-screen flex bg-[#090d16] text-slate-100">
      {/* Sidebar */}
      <aside
        className={`fixed inset-y-0 left-0 z-40 w-68 bg-slate-950 border-r border-slate-800/90 flex flex-col transition-transform lg:translate-x-0 lg:static ${
          mobileMenuOpen ? "translate-x-0" : "-translate-x-full"
        }`}
      >
        <div className="p-5 border-b border-slate-800/90 flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <div className="w-9 h-9 rounded-xl bg-gradient-to-br from-indigo-500 to-sky-500 flex items-center justify-center shadow-lg shadow-indigo-500/20">
              <Sparkles className="w-5 h-5 text-white" />
            </div>
            <div>
              <div className="text-base font-bold text-white tracking-tight">PathForge AI</div>
              <div className="text-[11px] text-slate-400">SVC Buildathon 2026</div>
            </div>
          </div>
          <button
            onClick={() => setMobileMenuOpen(false)}
            className="lg:hidden text-slate-400 hover:text-white"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Active Student Switcher */}
        <div className="p-4 border-b border-slate-800/80">
          <label className="text-[11px] uppercase tracking-wider text-slate-500 font-semibold">
            Active Student
          </label>
          <select
            value={activeStudent.id}
            onChange={(e) => setActiveStudentId(e.target.value)}
            className="w-full mt-1.5 px-3 py-2 rounded-xl bg-slate-900 border border-slate-800 text-xs text-white focus:outline-none focus:border-indigo-500"
          >
            {students.map((s) => (
              <option key={s.id} value={s.id}>
                {s.name} ({s.gpa} CGPA)
              </option>
            ))}
          </select>
        </div>

        {/* Navigation */}
        <nav className="flex-1 p-3 space-y-1 overflow-y-auto">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            const active = activeTab === item.id;
            return (
              <button
                key={item.id}
                onClick={() => {
                  setActiveTab(item.id);
                  setMobileMenuOpen(false);
                }}
                className={`w-full flex items-center gap-3 px-3.5 py-2.5 rounded-xl text-sm font-medium transition cursor-pointer ${
                  active
                    ? "bg-indigo-600/20 text-indigo-300 border border-indigo-500/30"
                    : "text-slate-400 hover:text-white hover:bg-slate-900"
                }`}
              >
                <Icon className={`w-4 h-4 ${active ? "text-indigo-400" : "text-slate-500"}`} />
                {item.label}
              </button>
            );
          })}
        </nav>

        <div className="p-4 border-t border-slate-800/80 text-[11px] text-slate-500">
          Problem Statement 01 • 7-in-1 Education & Career Intelligence
        </div>
      </aside>

      {/* Main Content */}
      <div className="flex-1 flex flex-col min-w-0">
        {/* Mobile Topbar */}
        <header className="lg:hidden px-4 py-3 bg-slate-950 border-b border-slate-800 flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Sparkles className="w-5 h-5 text-indigo-400" />
            <span className="font-bold text-white text-sm">PathForge AI</span>
          </div>
          <button
            onClick={() => setMobileMenuOpen(true)}
            className="p-2 rounded-lg bg-slate-900 text-slate-300"
          >
            <Menu className="w-5 h-5" />
          </button>
        </header>

        <main className="flex-1 p-5 sm:p-8 max-w-7xl w-full mx-auto">
          {activeTab === "students" && (
            <StudentManagementModule
              students={students}
              activeStudent={activeStudent}
              onSelectStudent={setActiveStudentId}
              onAddStudent={handleAddStudent}
              onNavigate={setActiveTab}
            />
          )}
          {activeTab === "admissions" && <AdmissionAssistantModule />}
          {activeTab === "performance" && <PerformancePredictionModule student={activeStudent} />}
          {activeTab === "resume" && <ResumeAnalyzerModule student={activeStudent} />}
          {activeTab === "careers" && (
            <CareerRecommendationModule
              student={activeStudent}
              onStartLearningPath={handleStartLearningPath}
            />
          )}
          {activeTab === "learning" && (
            <LearningPathModule
              student={activeStudent}
              initialTargetRole={selectedCareerForPath}
            />
          )}
          {activeTab === "interview" && <InterviewPrepModule />}
        </main>
      </div>
    </div>
  );
}
