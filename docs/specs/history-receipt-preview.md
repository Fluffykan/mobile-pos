# Full-height History receipt preview

## Purpose and scope

Give the selected receipt on History the same full-height preview treatment as the Stashed sales preview. The History page remains a split view: completed sales on the left, and the selected sale's receipt under a clear heading on the right. The change concerns the visible preview area and its behavior as the window changes size.

**Sources:** The user's 2026-12-03 request that the History receipt preview fill the screen like the Stashed sales preview (`USER`); [PLAN.md](../../PLAN.md), Transaction history and Required feature 5 (`PLAN`); [technical design requirements](../tech_design_requirements.md), Desktop interface (`TECH`); [pos-ui-refresh.md](pos-ui-refresh.md), POS-UI-002 and POS-UI-008–009 (`UI`); [warehouse-pos.md](warehouse-pos.md), POS-HIST-003–005 (`POS`); and [paynow-qr.md](paynow-qr.md), PAYNOW-005, PAYNOW-007, and PAYNOW-010 (`QR`). The product input and sales report samples were reviewed; neither defines History preview layout.

**Inputs:** The History tab, a visible highlighted completed sale, window size changes, and that sale's saved receipt and optional PayNow QR state. **Outputs:** A receipt preview occupying the available right-side content height, with readable receipt text and any applicable QR or QR status.

## Source reconciliation

The phrase “full screen” could refer to a new window covering the whole application. The user's comparison to Stashed sales and the existing PLAN and TECH requirement for a History split view instead support a preview that fills the available right pane. The orchestrator confirmed this interpretation on 2026-12-03. The heading and any PayNow QR or status share that pane; their space is accounted for when the receipt area fills the remainder. [USER; PLAN: Transaction history; TECH: Desktop interface; orchestrator decision]

## Acceptance criteria

| ID | Acceptance criterion | Trace |
| --- | --- | --- |
| HIST-PREVIEW-001 | On History, the receipt preview occupies the available height of the right side of the split view beneath its `Receipt preview` heading. With a selected sale, its receipt is not confined to a short, fixed-height region while unused vertical space remains below it. The right-side preview presents at least the same full-height treatment as the Stashed sales preview, accounting for History's additional QR content when present. | USER: full-screen preview like Stashed sales; PLAN: Transaction history split view; POS: POS-HIST-003; orchestrator decision |
| HIST-PREVIEW-002 | At the supported minimum window size of 820 × 560 and at larger window sizes, resizing the application keeps the History list and right-side preview visible and usable. The preview grows and shrinks with its available space, including when the split-view divider is adjusted; its heading, receipt text, and any QR or status are not clipped or overlapped at the normal split position. | USER: full-screen preview; TECH: Desktop interface reflow; UI: POS-UI-002; orchestrator decision |
| HIST-PREVIEW-003 | When receipt text exceeds the space available in the preview, the cashier can scroll to read the whole receipt, including its final totals and payment method. When an eligible PayNow receipt has a QR, the QR and its relevant status remain visible or reachable by scrolling within the right-side preview; the code retains its specified width and is not distorted to fill the pane. | USER: current partial scroll view; PLAN: receipt contents; POS: POS-HIST-004; QR: PAYNOW-005, PAYNOW-007, PAYNOW-010; receipt-qr-width.md: RQR-WIDTH-001–003 |
| HIST-PREVIEW-004 | Clicking a visible History row highlights it and displays that sale's receipt in the expanded right-side preview. Changing search or date filters retains that preview while the highlighted sale remains visible; filtering the sale out or clearing the selection clears the preview and its QR or QR status. Deletion checkboxes do not change the preview or print target. | PLAN: Transaction history; UI: POS-UI-008–009; POS: POS-HIST-003, POS-HIST-005 |
| HIST-PREVIEW-005 | With no highlighted History sale, the full-height right-side preview still shows an empty selection state rather than stale receipt or QR content. Selecting another sale or correcting a filter restores the corresponding preview without changing saved transactions. A QR render error is shown as an error state while the sale remains available for retry from History. | UI: POS-UI-008; QR: PAYNOW-010; TECH: local data and recovery |

## Error, recovery, and boundary behavior

- The layout must also accommodate receipts with many item lines, the 32-character receipt text width, a PayNow QR, and a no-QR explanation. Overflow remains reachable; no portion of a saved receipt is dropped because the window is short. [HIST-PREVIEW-002–003; POS-HIST-004; QR]
- If a search or date filter hides the highlighted row, the receipt and QR state clear with the selection. Restoring a valid filter lets the cashier select and view the sale again. [HIST-PREVIEW-004–005; UI: POS-UI-008]
- Preview layout or QR rendering failure does not alter the completed sale. Historical printing and retry follow existing receipt and QR rules. [HIST-PREVIEW-005; POS-HIST-005; QR: PAYNOW-010]

## Exclusions

- Receipt text, QR payload, QR sizing relative to the receipt text, printed output, transaction selection rules, and saved sale details remain governed by their existing specifications. [POS; QR; receipt-qr-width.md]
- This feature does not add a separate full-window receipt mode or change the Stashed sales page. [USER: comparison to Stashed sales; PLAN and TECH: split view; orchestrator decision]

## Requirement changes

- 2026-12-03: Initial specification for the user's History preview sizing correction. It adds full-height right-pane behavior while preserving the existing History split view, selection semantics, and PayNow receipt content. The orchestrator resolved the “full screen” ambiguity as filling the available right pane, matching Stashed sales. [USER; PLAN; TECH; orchestrator decision]
