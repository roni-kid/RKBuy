import { NextResponse } from "next/server";
import { analyzeResumeHeuristic } from "@/lib/ml-engine";
import { generateWithLLM } from "@/lib/llm";

export async function POST(req: Request) {
  try {
    const body = await req.json();
    const resumeText = String(body.resumeText || "");
    const targetRole = String(body.targetRole || "AI / ML Engineer");

    if (!resumeText.trim()) {
      return NextResponse.json({ error: "Resume text is required" }, { status: 400 });
    }

    const baseResult = analyzeResumeHeuristic(resumeText, targetRole);

    const llmSummary = await generateWithLLM(
      "You are an expert technical recruiter and ATS specialist. Give a concise 2-sentence executive critique of this resume for the target role.",
      `Target Role: ${targetRole}\nATS Score: ${baseResult.atsScore}/100\nMissing Skills: ${baseResult.missingSkills.join(", ")}\nResume:\n${resumeText.slice(0, 1800)}`
    );

    if (llmSummary) {
      baseResult.summary = llmSummary;
      baseResult.engine = "llm-enhanced";
    }

    return NextResponse.json(baseResult);
  } catch {
    return NextResponse.json({ error: "Failed to analyze resume" }, { status: 400 });
  }
}
