# Receipt PayNow QR width specification

## Purpose and scope

Make a completed sale's PayNow QR the same displayed width as the receipt's 32-character text block and place it below the complete receipt text. This applies to the History receipt preview, the immediate receipt print after sale completion, and a receipt reprint from History. The change concerns the QR's size and placement only; QR eligibility and payment content remain governed by [paynow-qr.md](paynow-qr.md).

**Sources:** The user's 2026-12-01 request to adjust the receipt QR to the width of the receipt text element and subsequent request to place it below the receipt at the same width; [PLAN.md](../../PLAN.md), which specifies a compact 32-character-wide receipt and immediate and historical printing; [technical design requirements](../tech_design_requirements.md), which require JavaFX printing from locally stored sale data; and [paynow-qr.md](paynow-qr.md), especially PAYNOW-005 and PAYNOW-010. The product CSV sample referenced by PLAN.md is not present in the workspace; its product fields have no bearing on QR layout.

**Inputs:** An eligible completed PayNow sale, the receipt text as rendered on a given preview or printer surface, and the available preview or printer width and height. **Outputs:** A square QR block below the complete receipt text, at that text block's width in preview or on paper, or a clear print error when the printer cannot accommodate a scannable code at that width.

## Source reconciliation and decision

- The user's “text element” refers to the receipt's full 32-character text block, measured in the font used for that receipt surface. It does not mean the full width of a surrounding preview control, pane, or printable page. The orchestrator resolved this wording after the ambiguity was reported. [USER: QR width request; PLAN: 32-character receipt; orchestrator decision]
- PAYNOW-005 requires the QR and its clear margin to fit the printable width but does not set an exact target width. This specification adds that target while retaining PAYNOW-005's scannability and no-clipping behavior. [USER: QR width request; PAYNOW-005; orchestrator decision]
- The later placement request adds reading order: all receipt text precedes the QR. Existing RQR-WIDTH-004 permits a separate QR page when the remaining space below the receipt text cannot fit the target-width code; the QR then occupies the immediately following printed page. In History preview, the PayNow advisory follows the QR so it does not interrupt the receipt-to-QR sequence. [USER: below-receipt request; RQR-WIDTH-004; orchestrator decision]

## Acceptance criteria

| ID | Acceptance criterion | Trace |
| --- | --- | --- |
| RQR-WIDTH-001 | In History preview of an eligible PayNow receipt, the QR's outer square, including its required clear margin, spans the same horizontal width as one complete 32-character receipt text row in the preview's receipt font. It is aligned to that text block, not to the surrounding preview control or split pane. The QR remains square and visually readable. | USER: QR width request; PLAN: 32-character receipt; PAYNOW-005; orchestrator decision |
| RQR-WIDTH-002 | On an immediate print and a History reprint of an eligible PayNow receipt, the printed QR's outer square, including its required clear margin, spans the same horizontal width as one complete 32-character receipt text row in the printed receipt font, allowing only physical raster or printer rounding. The QR remains square, scannable, within the printable area, and separate from the receipt text. | USER: QR width request; PLAN: receipt printing and 32-character rows; TECH: JavaFX printing; PAYNOW-005; orchestrator decision |
| RQR-WIDTH-003 | The receipt text width is determined for each surface from its own receipt font. A different History preview size or selected printer page size does not make the QR expand to fill the available control or page width or shrink below the text-block width while claiming a successful QR print. | USER: QR width request; PLAN: 32-character receipt; PAYNOW-005; orchestrator decision |
| RQR-WIDTH-004 | If the selected printer's printable width or height cannot accommodate the target-width QR with its clear margin at a scannable size, printing reports the sizing problem instead of producing a clipped, distorted, or too-small QR. The completed sale remains saved once and available for retry or reprint from History. A separate QR page is acceptable when it preserves the same target width. | PAYNOW-005 and PAYNOW-010: fit, scannability, failure and retry; PLAN: print failure must not duplicate sale; TECH: local printing; orchestrator decision |
| RQR-WIDTH-005 | Receipts that do not show a PayNow QR under PAYNOW-004 and PAYNOW-007 have no QR-size placeholder. Changing QR width does not change the encoded UEN, amount, reference, payment eligibility, receipt text, sale totals, or saved sale. | PAYNOW-004, PAYNOW-006–010; PLAN: saved history and receipt content; USER: width-only request |
| RQR-LAYOUT-001 | In the History preview of an eligible PayNow receipt, the QR appears immediately below the complete receipt text, after its final text line. No payment advisory or other content appears between the receipt text and QR; any PayNow advisory appears below the QR. The QR's left and right edges align with the 32-character receipt text block as specified by RQR-WIDTH-001. | USER: below-receipt and same-width request; PLAN: History receipt preview; RQR-WIDTH-001; orchestrator decision |
| RQR-LAYOUT-002 | On an immediate print and a History reprint of an eligible PayNow receipt, the QR follows the final receipt text line without covering any receipt text. It appears below that line on the same page when a full target-width, scannable QR fits in the remaining printable space; otherwise it appears on the immediately following page, with no intervening blank page or content. Its width and printable fit continue to satisfy RQR-WIDTH-002–004. | USER: below-receipt and same-width request; PLAN: receipt printing and reprinting; TECH: JavaFX printing; RQR-WIDTH-002–004; orchestrator decision |

## Boundary and recovery behavior

- The comparison width is the complete 32-character receipt row, even if some actual rows contain fewer characters. Receipt text may include an item name, separator, or aligned total; none of those particular rows changes the QR width. [RQR-WIDTH-001–003]
- The clear margin is part of the QR block's outer measured width and must remain clear after display and printing. Matching only the dark QR modules to the text width would make the whole block wider than requested. [RQR-WIDTH-001–002; PAYNOW-005]
- Printer paper size and margins may vary. When the target width fits but not beneath the last text row, a separate QR page may carry the same-width code. When the width itself cannot fit, the print error and retry behavior in RQR-WIDTH-004 applies. [RQR-WIDTH-002, RQR-WIDTH-004]
- The placement rule applies to both History preview and printed receipts, including long receipts that use more than one printed page. The QR follows the final text page. [RQR-LAYOUT-001–002]

## Exclusions

- This change does not resize QR codes for stashed-sale previews or sales summaries, where PayNow QR is excluded. [PAYNOW-008]
- This change does not alter PayNow payload generation, UEN Settings, sale completion, payment verification, or the 32-character receipt text format. [USER: width-only request; PAYNOW-001–009; PLAN: receipt format]

## Requirement changes

- 2026-12-01: Initial specification for the later user request. It makes the target width explicit for History preview and both receipt print paths while retaining the prior printable-fit and recovery criteria. [USER; PAYNOW-005, PAYNOW-010; orchestrator decision]
- 2026-12-03: Added RQR-LAYOUT-001–002 for the user's below-receipt placement request. Preserved RQR-WIDTH-001–005 and their same-width and printer recovery rules. Clarified that an advisory follows the QR in History preview and that a QR that cannot fit below text on the same printed page follows on the next page. [USER: below-receipt and same-width request; RQR-WIDTH-004; orchestrator decision]
