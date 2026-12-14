---
name: explain-a-topic
description: Teach a topic or explain how a system works when the reader needs a working mental model. Choose plain language, a diagram, interactive HTML, or a narrated video to suit the learning question.
---

# Explain a topic

Identify what the reader wants to understand well enough to predict, do, or decide. Infer their starting point from the request. For a system walkthrough, follow one concrete input to an observable result. Name who makes each decision, what information crosses each boundary, and how the outcome is checked. Ground project examples in the implementation, design, or recorded evidence. Mark proposed behavior and measured behavior where each appears.

Honor the requested medium. When the reader leaves it open, choose the format that makes the difficult part easiest to grasp.

- **Prose** works for a definition or short procedure. Aim for relaxed ASD-STE100-inspired English. Use one term per concept, active verbs, and one action per instruction. Define a technical term where it first matters. Claim formal compliance only after checking the applicable specification.
- **Diagrams or images** work when the difficulty is where things are, how parts connect, or what waits for what. For a software flow, label arrows with the information that moves. Walk through one consequential branch in the caption.
- **Interactive HTML** works when the reader can learn by changing something. Give them a meaningful control, such as delaying an input or stepping through a request. Show the resulting state where the change occurs. Deliver a usable page and exercise the control before handoff.
- **Explainer video** works when timing, motion, or a guided reveal carries the idea. Storyboard the example around the moment the mechanism becomes clear. Synchronize the narration with what changes on screen. Use local text-to-speech when suitable, or the reader's authorized narration service. Render the video and check playback, speech timing, and label legibility.

Let the example answer a prediction a reader could make: if an input is missing, a check fails, or a parameter changes, what happens next and why? Link the source that lets them verify the answer. Use chat for one-off explanations unless the reader wants a file or the chosen format needs one. Follow the repository's required format and location for hard-task explanations.
