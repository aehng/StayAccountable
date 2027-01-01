// Whether a partner can say a flag was right or wrong. Off: nothing is shown and nothing is written.
// To turn it on, set this to true, deploy the database rules, then deploy hosting. The phone app has its
// own switch (the flagFeedback build property).
export const FEEDBACK = false;

/** What [uid] answered about a flag: true, false, or null for no answer. */
export const answerOf = (event, uid) => event.labels?.[uid]?.right ?? null;

/** The answer after pressing Right (true) or Wrong (false). Pressing the chosen one clears it. */
export const pressed = (current, right) => (current === right ? null : right);
