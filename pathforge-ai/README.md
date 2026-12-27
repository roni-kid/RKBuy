# PathForge AI — Education & Career Intelligence Platform

**SVC Buildathon 2026 | Problem Statement 01: AI-Powered Education & Career Intelligence Platform**

PathForge AI is a unified **7-in-1 AI-powered education and career intelligence platform** that guides students from admission to placement using a hybrid ML/NLP engine with optional Gemini / OpenAI LLM enhancement.

## Core Modules (All 7 Problem Statement 01 Areas)

1. **Smart Student Management** — Cohort KPIs, student roster with search/filter, enrollment modal, and global active-student profile switching.
2. **AI Admission Assistant** — 24/7 AI admissions counselor + instant eligibility and merit scholarship calculator.
3. **Student Performance Prediction** — Interactive what-if ML simulator predicting final CGPA, placement readiness, and academic risk with Recharts visualizations.
4. **AI Resume Analyzer** — Paste or upload `.txt`/`.md` resumes for ATS scoring, matched/missing role skills, section audits, and impact bullet rewrites.
5. **Career Recommendation Engine** — Weighted skill-overlap matching across 6+ high-growth roles with salary, demand growth, and one-click roadmap generation.
6. **Personalized Learning Path Generator** — Week-by-week upskilling roadmap dynamically built from each student's missing skills with interactive progress tracking.
7. **AI Interview Preparation Assistant** — Role-specific technical, system design, and behavioral mock interviews with 4-axis rubric scoring and reference answers.

## Tech Stack

- **Framework:** Next.js 15 (App Router) + React 19 + TypeScript
- **Styling:** Tailwind CSS v4 + Lucide React Icons
- **Data Visualization:** Recharts
- **AI / ML:** Built-in hybrid ML/NLP engine (`src/lib/ml-engine.ts`) + optional Google Gemini / OpenAI API integration (`src/lib/llm.ts`)

## Quick Start

```bash
# 1. Install dependencies
npm install

# 2. (Optional) Configure environment variables for LLM enhancement
cp .env.example .env.local
# Add GEMINI_API_KEY or OPENAI_API_KEY in .env.local
# Note: The platform works out-of-the-box without any API key using its built-in hybrid ML/NLP engine.

# 3. Run development server
npm run dev
```

Open [http://localhost:3000](http://localhost:3000) in your browser.

## Project Documentation

The complete 12-section SVC Buildathon 2026 jury documentation is available in [`docs/PROJECT_DOCUMENTATION.md`](./docs/PROJECT_DOCUMENTATION.md).
