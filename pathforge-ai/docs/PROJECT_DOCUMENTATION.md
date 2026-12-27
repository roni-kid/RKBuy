# PathForge AI — SVC Buildathon 2026 Project Documentation

**Primary Problem Statement:** Problem Statement 01 — AI-Powered Education & Career Intelligence Platform  
**Project Title:** PathForge AI (7-in-1 Education & Career Intelligence Platform)

---

## 1. Project Overview
PathForge AI is a unified, full-stack web application designed to bridge the gap between university admissions, academic tracking, and career placement. By combining all seven suggested areas of Problem Statement 01 into a single cohesive workspace, PathForge AI empowers both students and academic advisors with real-time predictive analytics, ATS resume optimization, career matching, personalized learning roadmaps, and AI mock interview coaching.

## 2. Problem Statement
Higher-education institutions and students face fragmented workflows across the student lifecycle:
- Prospective students struggle to navigate program cutoffs, fees, and scholarship eligibility.
- Advisors lack real-time early-warning systems to identify at-risk students before final exams or placement drives.
- Students often apply to roles without knowing their ATS resume score, exact skill gaps, or how to structure a focused upskilling plan.
- Interview preparation is generic rather than tailored to role-specific rubrics.

## 3. Proposed Solution
PathForge AI unifies seven intelligent modules around a shared **Active Student Profile**:
1. **Smart Student Management:** Central cohort dashboard with KPIs, search/filtering, enrollment modal, and instant profile switching.
2. **AI Admission Assistant:** Interactive counselor chat paired with a real-time eligibility and merit scholarship calculator.
3. **Student Performance Prediction:** What-if ML simulator predicting final CGPA, placement readiness score (0–100%), and risk tier.
4. **AI Resume Analyzer:** ATS compatibility scoring, keyword extraction, section-by-section audit, and STAR-format bullet rewrites.
5. **Career Recommendation Engine:** Skill-overlap matching across high-growth tech/analytics roles with one-click handoff to roadmap generation.
6. **Personalized Learning Path Generator:** Dynamic week-by-week upskilling roadmap with milestone checkboxes and curated resources.
7. **AI Interview Preparation Assistant:** Role-specific technical, system design, and behavioral practice with 4-axis rubric evaluation.

## 4. System Architecture
```
[ Next.js 15 App Router Frontend (React 19 + Tailwind CSS v4 + Recharts) ]
                                   │
                    REST JSON APIs (/api/*)
                                   │
    ┌──────────────────────────────┴──────────────────────────────┐
    ▼                                                             ▼
[ Hybrid ML/NLP Engine ]                                [ Optional LLM Layer ]
(src/lib/ml-engine.ts)                                  (src/lib/llm.ts)
- Weighted Linear/Logistic Predictor                    - Google Gemini API
- Regex/Keyword ATS Parser                              - OpenAI Chat API
- Skill-Overlap Similarity Matcher                      - Graceful Fallback
- Rubric-Based Interview Evaluator
```

## 5. Technologies and Tools Used
- **Frontend:** Next.js 15 (App Router), React 19, TypeScript 5, Tailwind CSS v4, Lucide Icons, Recharts.
- **Backend:** Next.js Route Handlers (`src/app/api/*`) running on Node.js.
- **AI/ML:** Custom TypeScript ML/NLP scoring engine + optional Gemini (`gemini-2.0-flash`) / OpenAI (`gpt-4o-mini`) REST integration.
- **Tooling:** npm, TypeScript compiler (`tsc`), Git/GitHub.

## 6. Implementation Methodology
1. **Domain Modeling:** Defined strongly typed interfaces (`Student`, `CareerRole`, `PerformancePredictionResult`, `ResumeAnalysisResult`, `LearningPathResult`, `InterviewEvaluation`) in `src/lib/types.ts`.
2. **Hybrid Intelligence Engine:** Built deterministic, zero-latency ML/NLP algorithms in `src/lib/ml-engine.ts` so the platform is 100% functional offline or without API keys, then layered optional LLM enrichment in `src/lib/llm.ts`.
3. **API-First Design:** Exposed six dedicated REST endpoints (`/api/admissions`, `/api/performance`, `/api/resume`, `/api/careers`, `/api/learning-path`, `/api/interview`).
4. **Modular UI:** Implemented seven focused React modules inside `src/components/modules/` connected by a shared sidebar and active-student state in `PathForgeApp.tsx`.

## 7. AI/ML Model Details
- **Student Performance & Placement Readiness Model:** Weighted multi-feature fusion model combining normalized CGPA (24%), coding practice hours (16%), project portfolio (16%), internships (12%), skill breadth (12%), attendance (10%), and assignment completion (10%), plus a momentum-anchored final CGPA estimator.
- **ATS Resume Analyzer:** Multi-factor NLP pipeline performing case-insensitive token boundary skill extraction, 6-section structural auditing, quantified-impact regex detection, and passive-to-action-verb bullet rewriting.
- **Career Recommendation Engine:** Weighted skill-overlap similarity scoring (`requiredSkills` 88% weight + `niceToHaveSkills` 12% bonus) with estimated weeks-to-readiness.
- **Interview Evaluator:** 4-axis rubric scorer (Technical Depth, Clarity, Structure, Relevance) combining key-concept coverage, structural signpost detection, and optional LLM coaching tips.

## 8. Dataset Information
- **Synthetic Cohort Dataset (`src/lib/data.ts`):** Curated representative student profiles spanning B.Tech AI & ML, B.Tech IT, B.Tech Data Science, and MCA Cloud & DevOps, complete with multi-semester GPA/readiness trajectories and realistic resumes.
- **Career & Skill Taxonomy:** 6 target roles with required/nice-to-have skills, INR salary ranges, YoY demand growth, and hiring companies.
- **Admissions & Interview Banks:** 4 degree/diploma programs with cutoff/scholarship rules and 6 role-aligned interview questions with key evaluation points and model answers.

## 9. API Integrations
- `POST /api/admissions` — Conversational admissions Q&A and structured eligibility/scholarship calculation.
- `POST /api/performance` — Real-time CGPA, placement readiness, and risk prediction.
- `POST /api/resume` — ATS scoring, skill-gap extraction, section audit, and bullet rewrites.
- `POST /api/careers` — Ranked career recommendations from a student's skill list.
- `POST /api/learning-path` — Dynamic multi-week learning roadmap generation.
- `POST /api/interview` — 4-axis rubric evaluation of mock interview answers.
- **External LLM APIs (Optional):** Google Gemini `generateContent` API and OpenAI `chat/completions` API configured via `.env.local`.

## 10. Screenshots of the Application
Capture up to 8 PNG/JPG screenshots from the running app at `http://localhost:3000`:
1. Smart Student Management & Cohort KPIs
2. AI Admission Assistant & Eligibility Calculator
3. Student Performance Prediction & Recharts Analytics
4. AI Resume Analyzer (ATS Score & Bullet Rewrites)
5. Career Recommendation Engine
6. Personalized Learning Path Generator
7. AI Interview Preparation Assistant & Rubric Feedback

## 11. Challenges Faced
- **Zero-Friction Demo vs. Real LLM Quality:** Solved by building a hybrid architecture where deterministic ML/NLP algorithms deliver instant, reliable results out-of-the-box and seamlessly upgrade with Gemini/OpenAI when API keys are present.
- **Cross-Module State Cohesion:** Solved by lifting the active student profile and career-to-learning-path handoff into the top-level shell so switching a student immediately updates Performance Prediction, Resume Analysis, Career Matching, and Learning Paths.

## 12. Future Enhancements
- PostgreSQL + Prisma persistence with role-based authentication (Student, Advisor, Admin).
- Native PDF resume parsing and voice-based mock interviews using Web Speech / Realtime Audio APIs.
- Institutional LMS integration (Moodle/Canvas) and live job-board scraping for real-time skill demand updates.
