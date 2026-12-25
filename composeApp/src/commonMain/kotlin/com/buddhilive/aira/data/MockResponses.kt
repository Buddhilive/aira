package com.buddhilive.aira.data

import com.buddhilive.aira.currentTimeMillis
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.PromptSuggestion

object MockData {
    val promptSuggestions: List<PromptSuggestion> = listOf(
        PromptSuggestion(
            title = "Compare Therapies",
            subtitle = "SGLT2i vs GLP-1 RA in T2DM with CKD",
            prompt = "Compare SGLT2 inhibitors and GLP-1 receptor agonists for patients with Type 2 diabetes and chronic kidney disease.",
        ),
        PromptSuggestion(
            title = "Lab Interpretation",
            subtitle = "Microcytic anemia differential workup",
            prompt = "Walk through a structured differential diagnosis for microcytic anemia with low ferritin and elevated RDW.",
        ),
        PromptSuggestion(
            title = "PubMed Evidence Review",
            subtitle = "Toggle PubMed for cited guideline abstracts",
            prompt = "Review recent PubMed evidence on first-line pharmacotherapy for heart failure with preserved ejection fraction (HFpEF).",
        ),
        PromptSuggestion(
            title = "Sepsis 1-Hour Bundle",
            subtitle = "Resuscitation targets & vasopressor escalation",
            prompt = "Summarize the Surviving Sepsis Campaign 1-hour bundle and initial hemodynamic resuscitation targets.",
        ),
    )

    fun initialConversations(): List<Conversation> {
        val now = currentTimeMillis()
        val hour = 3_600_000L
        val day = 86_400_000L

        return listOf(
            Conversation(
                id = "sample-sglt2-ckd",
                title = "SGLT2i vs GLP-1 RA in CKD",
                updatedAtMs = now - hour * 2,
                messages = listOf(
                    ChatMessage(
                        id = "m-1",
                        role = MessageRole.USER,
                        content = "Compare SGLT2 inhibitors and GLP-1 receptor agonists for patients with Type 2 diabetes and chronic kidney disease.",
                        timestampMs = now - hour * 2 - 120_000L,
                    ),
                    ChatMessage(
                        id = "m-2",
                        role = MessageRole.ASSISTANT,
                        timestampMs = now - hour * 2,
                        content = """
                            ## Cardiorenal Comparison in T2DM + CKD

                            Both **SGLT2 inhibitors (SGLT2i)** and **GLP-1 receptor agonists (GLP-1 RA)** provide organ protection beyond glycemic control, and guidelines frequently recommend *combining* them when tolerated.

                            | Feature | SGLT2 Inhibitors | GLP-1 Receptor Agonists |
                            | --- | --- | --- |
                            | Primary Renal Benefit | Slows eGFR decline, lowers albuminuria | Reduces progression of macroalbuminuria |
                            | Heart Failure (HFpEF/HFrEF) | **Strong reduction** in hospitalization | Modest benefit (weight/metabolic) |
                            | A1C Lowering | 0.5% – 0.8% | **1.0% – 1.8%** |
                            | Weight Reduction | 2 – 4 kg | **5 – 15% body weight** |
                            | eGFR Initiation Threshold | Typically eGFR ≥ 20 mL/min/1.73m² | Most agents safe down to eGFR 15 |

                            ### Key Clinical Caveats
                            - Expect an acute, reversible **eGFR dip of 3–5 mL/min/1.73m²** after starting an SGLT2i; do *not* discontinue solely for this finding.
                            - Counsel patients on **sick-day rules** (hold SGLT2i during severe illness or prolonged fasting to reduce euglycemic DKA risk).
                            - Titrate GLP-1 RA slowly to minimize nausea and gastrointestinal intolerance.

                            > **Research Note:** Landmark trials such as *DAPA-CKD*, *EMPA-KIDNEY*, and *FLOW* support prioritizing these classes independently of baseline `HbA1c`.
                        """.trimIndent(),
                    ),
                ),
            ),
            Conversation(
                id = "sample-anemia-workup",
                title = "Microcytic Anemia Workup",
                updatedAtMs = now - day,
                messages = listOf(
                    ChatMessage(
                        id = "m-3",
                        role = MessageRole.USER,
                        content = "Walk through a structured differential diagnosis for microcytic anemia (MCV < 80 fL) with low ferritin.",
                        timestampMs = now - day - 60_000L,
                        attachments = listOf(
                            AttachedFile(id = "att-1", name = "cbc_panel_summary.pdf", sizeBytes = 42_180L),
                        ),
                    ),
                    ChatMessage(
                        id = "m-4",
                        role = MessageRole.ASSISTANT,
                        timestampMs = now - day,
                        content = """
                            ## Microcytic Anemia Differential (MCV < 80 fL)

                            When **ferritin is low** (< 30 ng/mL in most adults without inflammation), the leading diagnosis is **iron deficiency anemia (IDA)**.

                            ### 1. Core Laboratory Pattern
                            1. **Iron Deficiency Anemia:** Low ferritin, high TIBC, low transferrin saturation (`< 20%`), elevated RDW.
                            2. **Thalassemia Trait:** Normal/high ferritin, elevated RBC count, typically normal RDW.
                            3. **Anemia of Chronic Disease:** Normal/high ferritin, low/normal TIBC, elevated CRP/ESR.
                            4. **Sideroblastic Anemia:** Elevated ferritin and iron, ringed sideroblasts on marrow exam.

                            ### 2. Quick Screening Index (Mentzer Index)
                            ```python
                            def mentzer_index(mcv: float, rbc_millions: float) -> str:
                                ratio = mcv / rbc_millions
                                if ratio < 13:
                                    return f"Mentzer = {ratio:.1f} -> Favors thalassemia trait"
                                return f"Mentzer = {ratio:.1f} -> Favors iron deficiency anemia"

                            print(mentzer_index(mcv=68.0, rbc_millions=4.1))
                            ```

                            ### 3. Next Diagnostic Steps
                            - Evaluate for **GI blood loss** (especially in adult males and postmenopausal females).
                            - Screen for **celiac disease** (`tTG-IgA`) when oral iron absorption is unexpectedly poor.
                            - *Disclaimer: This is a mock research summary and not a substitute for clinical judgment.*
                        """.trimIndent(),
                    ),
                ),
            ),
            Conversation(
                id = "sample-sepsis-bundle",
                title = "Sepsis 1-Hour Bundle Summary",
                updatedAtMs = now - day * 3,
                messages = listOf(
                    ChatMessage(
                        id = "m-5",
                        role = MessageRole.USER,
                        content = "Summarize the Surviving Sepsis Campaign 1-hour bundle and hemodynamic targets.",
                        timestampMs = now - day * 3 - 60_000L,
                    ),
                    ChatMessage(
                        id = "m-6",
                        role = MessageRole.ASSISTANT,
                        timestampMs = now - day * 3,
                        content = """
                            ## Surviving Sepsis Campaign — 1-Hour Bundle

                            The 1-hour bundle frames initial resuscitation as an immediate medical emergency starting from `Time Zero` (triage or earliest recognition).

                            | Element | Target / Action | Notes |
                            | --- | --- | --- |
                            | **Lactate** | Measure immediately | Re-measure within 2–4 h if initial > `2 mmol/L` |
                            | **Blood Cultures** | Obtain prior to antibiotics | Do *not* substantially delay antimicrobials |
                            | **Antibiotics** | Broad-spectrum IV | Within 1 h for septic shock / high likelihood |
                            | **Crystalloid Bolus** | `30 mL/kg` IV balanced crystalloid | For hypotension or lactate ≥ `4 mmol/L` |
                            | **Vasopressors** | Initiate if hypotensive | Maintain **MAP ≥ 65 mmHg** (norepinephrine first-line) |

                            ---

                            > **Tip:** Reassess perfusion frequently using capillary refill time, urine output (`≥ 0.5 mL/kg/h`), and dynamic fluid-responsiveness indices.
                        """.trimIndent(),
                    ),
                ),
            ),
        )
    }

    fun generateMockResponse(
        userPrompt: String,
        attachments: List<AttachedFile>,
    ): String {
        val lower = userPrompt.lowercase()
        val attachmentNote = if (attachments.isNotEmpty()) {
            val fileList = attachments.joinToString(", ") { "`${it.name}`" }
            "\n> **Attached context (mocked):** Reviewed $fileList alongside your query.\n\n"
        } else {
            ""
        }

        return when {
            "python" in lower || "power" in lower || "sample size" in lower || "consort" in lower || "trial" in lower -> {
                """
                ${attachmentNote}## Two-Arm RCT Sample Size & CONSORT Checklist

                For a parallel two-arm superiority trial comparing two proportions with equal allocation (`1:1`):

                ```python
                import math

                def sample_size_per_arm(p1: float, p2: float, alpha: float = 0.05, power: float = 0.80) -> int:
                    # Normal approximation (two-sided alpha=0.05, 80% power)
                    z_alpha = 1.96
                    z_beta = 0.84
                    p_bar = (p1 + p2) / 2.0
                    numerator = (z_alpha * math.sqrt(2 * p_bar * (1 - p_bar)) +
                                 z_beta * math.sqrt(p1 * (1 - p1) + p2 * (1 - p2))) ** 2
                    return math.ceil(numerator / ((p1 - p2) ** 2))

                print("Per arm (30% vs 45%):", sample_size_per_arm(0.30, 0.45))
                ```

                ### Key CONSORT Reporting Items
                1. **Randomization:** Sequence generation, allocation concealment, and blinding status.
                2. **Primary Endpoint:** Pre-specified outcome measure and clinically meaningful effect size.
                3. **Participant Flow:** Screened, randomized, lost to follow-up, and analyzed (*intention-to-treat*).
                4. **Harms:** Structured reporting of adverse events in each arm.

                *Adjust the final recruitment target upward by 10–15% to account for attrition.*
                """.trimIndent()
            }

            "diabetes" in lower || "sglt2" in lower || "glp-1" in lower || "ckd" in lower -> {
                """
                ${attachmentNote}## Evidence Synthesis: Diabetes & Renal Protection

                Current KDIGO and ADA consensus statements emphasize **guideline-directed organ protection** layered on top of lifestyle measures and metformin when appropriate.

                - **SGLT2i** reduce intraglomerular pressure via tubuloglomerular feedback and lower heart failure hospitalizations.
                - **GLP-1 RA** deliver stronger glycemic and weight reductions and show meaningful cardiovascular event reduction.
                - **Non-steroidal MRA** (e.g., finerenone) may be added for persistent albuminuria despite ACEi/ARB + SGLT2i.

                | Monitoring Parameter | Recommended Frequency |
                | --- | --- |
                | `eGFR` & `UACR` | Every 3–6 months (or annually if stable) |
                | Blood Pressure | Target `< 120–130/80` mmHg per tolerance |
                | Serum Potassium | Within 2–4 weeks after RAAS/MRA changes |

                > *Note: This response is generated by AIRA's local mock engine for UI demonstration.*
                """.trimIndent()
            }

            "anemia" in lower || "ferritin" in lower || "mcv" in lower || "rdw" in lower -> {
                """
                ${attachmentNote}## Microcytic Anemia Structured Workup

                A low `MCV` (< 80 fL) with reduced `ferritin` strongly points toward **iron deficiency**, which requires both *replacement* and *etiology investigation*.

                1. Confirm iron status with **serum ferritin**, **TIBC**, and **transferrin saturation**.
                2. Assess reticulocyte response **7–10 days** after initiating iron therapy.
                3. Rule out occult GI bleeding, menorrhagia, or malabsorption syndromes.

                ```text
                Low MCV (< 80 fL)
                 ├── Low Ferritin  -> Iron Deficiency Anemia (investigate source)
                 ├── Normal/High   -> Check Mentzer Index & CRP/ESR
                 │    ├── RDW high -> Mixed deficiency or early IDA
                 │    └── RBC high -> Hemoglobin electrophoresis (Thalassemia)
                 └── Ringed Sideroblasts -> Consider Sideroblastic Anemia
                ```
                """.trimIndent()
            }

            "sepsis" in lower || "lactate" in lower || "vasopressor" in lower -> {
                """
                ${attachmentNote}## Rapid Sepsis Resuscitation Summary

                Key priorities in the first **60 minutes** of suspected sepsis:

                - Draw **serum lactate** and **2 sets of blood cultures** immediately.
                - Administer **broad-spectrum IV antibiotics** promptly.
                - Infuse `30 mL/kg` **balanced crystalloid** for hypotension or lactate ≥ `4 mmol/L`.
                - Start **norepinephrine** if mean arterial pressure remains `< 65 mmHg`.

                > **Escalation cue:** Consider adding **vasopressin** (`0.03 U/min`) as a second-line agent if norepinephrine requirements rise.
                """.trimIndent()
            }

            else -> {
                """
                ${attachmentNote}## Research Summary

                I analyzed your request regarding: *"$userPrompt"*

                ### Key Takeaways
                - **Framing:** Formulate a focused **PICO** question (Population, Intervention, Comparator, Outcome) to sharpen literature retrieval.
                - **Evidence Hierarchy:** Prioritize systematic reviews, meta-analyses, and multicenter RCTs before observational cohorts.
                - **Safety Check:** Cross-reference dosing, renal/hepatic adjustments, and contraindications against primary labeling.

                | Step | Suggested Action | Status |
                | --- | --- | --- |
                | 1. Literature Scan | Query PubMed / Cochrane with MeSH terms | Recommended |
                | 2. Appraisal | Evaluate bias risk & confidence intervals | Pending |
                | 3. Synthesis | Draft concise clinical evidence table | Ready |

                ```markdown
                # Follow-up Prompt Idea
                Ask me to compare two treatments, generate a Python biostats snippet,
                or outline a clinical guideline checklist.
                ```

                *This is a simulated response from AIRA's mock assistant. Configure `HF_TOKEN` and download MedGemma in **Settings** to preview local model management.*
                """.trimIndent()
            }
        }
    }
}
