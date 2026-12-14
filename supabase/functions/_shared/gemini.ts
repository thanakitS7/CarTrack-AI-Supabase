// Shared helper: เรียก Google Gemini API (ฟรีโควต้า) เพื่อสร้างข้อความภาษาไทย
// ต้องตั้ง secret GEMINI_API_KEY ไว้ก่อน (ดูคำสั่งใน DEPLOY.md)

const GEMINI_MODEL = "gemini-flash-latest"; // alias ของ Google ที่ชี้ไปรุ่น flash ล่าสุดเสมอ

export async function askGemini(systemInstruction: string, userPrompt: string): Promise<string> {
  const apiKey = Deno.env.get("GEMINI_API_KEY");
  if (!apiKey) {
    throw new Error("ยังไม่ได้ตั้งค่า GEMINI_API_KEY ใน Supabase secrets");
  }

  const url = `https://generativelanguage.googleapis.com/v1beta/models/${GEMINI_MODEL}:generateContent?key=${apiKey}`;

  const res = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      systemInstruction: {
        parts: [{ text: systemInstruction }],
      },
      contents: [
        {
          role: "user",
          parts: [{ text: userPrompt }],
        },
      ],
      generationConfig: {
        temperature: 0.4,
        maxOutputTokens: 1024,
      },
    }),
  });

  if (!res.ok) {
    const errText = await res.text();
    throw new Error(`Gemini API error ${res.status}: ${errText}`);
  }

  const data = await res.json();
  const text = data?.candidates?.[0]?.content?.parts?.map((p: any) => p.text).join("") ?? "";
  if (!text) {
    throw new Error("Gemini ไม่ส่งข้อความกลับมา (อาจโดน safety filter หรือ quota หมด)");
  }
  return text.trim();
}
