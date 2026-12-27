import { NextResponse } from "next/server";
import { generateLearningPath } from "@/lib/ml-engine";

export async function POST(req: Request) {
  try {
    const body = await req.json();
    const targetRole = String(body.targetRole || "AI / ML Engineer");
    const currentSkills: string[] = Array.isArray(body.currentSkills) ? body.currentSkills : [];
    const plan = generateLearningPath(targetRole, currentSkills);
    return NextResponse.json(plan);
  } catch {
    return NextResponse.json({ error: "Failed to generate learning path" }, { status: 400 });
  }
}
