import { NextResponse } from "next/server";
import { INTERVIEW_QUESTIONS } from "@/lib/data";
import { evaluateInterviewAnswer } from "@/lib/ml-engine";
import { generateWithLLM } from "@/lib/llm";

export async function POST(req: Request) {
  try {
    const body = await req.json();
    const questionId = String(body.questionId || "");
    const answer = String(body.answer || "");

    const question = INTERVIEW_QUESTIONS.find((q) => q.id === questionId) || INTERVIEW_QUESTIONS[0];
    if (!answer.trim()) {
      return NextResponse.json({ error: "Please provide an answer to evaluate." }, { status: 400 });
    }

    const evaluation = evaluateInterviewAnswer(question, answer);

    const llmTip = await generateWithLLM(
      "You are a senior FAANG interviewer. Give one specific, actionable 1-sentence improvement tip for the candidate's answer.",
      `Question: ${question.question}\nCandidate Answer: ${answer}`
    );

    if (llmTip) {
      evaluation.improvements = [llmTip, ...evaluation.improvements.slice(0, 2)];
      evaluation.engine = "llm-enhanced";
    }

    return NextResponse.json(evaluation);
  } catch {
    return NextResponse.json({ error: "Failed to evaluate interview answer" }, { status: 400 });
  }
}
