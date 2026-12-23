const { readFileSync } = require("node:fs");
const test = require("node:test");
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");

const PROJECT_ID = "gen-lang-client-0767520057";
const DATABASE_ID = "ai-studio-android-androids-bca27234-b996-4933-95f2-d2befe5fae34";

let testEnv;

test.before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: readFileSync("firestore.rules", "utf8"),
      host: "127.0.0.1",
      port: 8085,
    },
  });
});

test.after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

function dbFor(uid) {
  const ctx = uid ? testEnv.authenticatedContext(uid) : testEnv.unauthenticatedContext();
  return ctx.firestore({ databaseId: DATABASE_ID });
}

test("unauthenticated users cannot read or write profiles, favorites, or conversations", async () => {
  const db = dbFor(null);
  const now = new Date();
  await assertFails(db.collection("users").doc("alice").get());
  await assertFails(db.collection("users").doc("alice").collection("favorites").get());
  await assertFails(db.collection("users").doc("alice").collection("conversations").get());
  await assertFails(
    db.collection("users").doc("alice").collection("conversations").doc("conv_1").set({
      userId: "alice",
      title: "Anon Chat",
      modelId: "gemini-4-hydrogen",
      lastMessagePreview: "",
      messageCount: 0,
      temperature: 1.0,
      topP: 0.95,
      topK: 40,
      maxOutputTokens: 8192,
      thinkingLevel: "LOW",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("owner can create, read, update, and delete own profile and favorites", async () => {
  const db = dbFor("alice");
  const now = new Date(Date.now() - 1000);
  const profileRef = db.collection("users").doc("alice");

  await assertSucceeds(
    profileRef.set({
      userId: "alice",
      displayName: "Alice Dev",
      email: "alice@example.com",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(profileRef.get());

  const favRef = profileRef.collection("favorites").doc("gemini-4-hydrogen");
  await assertSucceeds(
    favRef.set({
      userId: "alice",
      modelId: "gemini-4-hydrogen",
      category: "GEMINI",
      displayName: "Gemini 4 Hydrogen",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(favRef.delete());
});

test("owner can create, rename, update settings, add messages, and delete own conversation", async () => {
  const db = dbFor("alice");
  const now = new Date(Date.now() - 1000);
  const convRef = db.collection("users").doc("alice").collection("conversations").doc("conv_001");

  await assertSucceeds(
    convRef.set({
      userId: "alice",
      title: "Kotlin Architecture Discussion",
      modelId: "gemini-4-hydrogen",
      lastMessagePreview: "Explain MVVM cleanly",
      messageCount: 1,
      temperature: 0.7,
      topP: 0.95,
      topK: 40,
      maxOutputTokens: 8192,
      thinkingLevel: "LOW",
      systemInstruction: "Be concise and accurate.",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    convRef.update({
      title: "Renamed Conversation",
      temperature: 1.2,
      updatedAt: new Date(),
    })
  );

  const msgRef = convRef.collection("messages").doc("msg_001");
  await assertSucceeds(
    msgRef.set({
      userId: "alice",
      conversationId: "conv_001",
      role: "user",
      text: "Analyze this PDF and summarize key decisions.",
      modelId: "gemini-4-hydrogen",
      status: "COMPLETED",
      attachmentsJson: '[{"name":"spec.pdf","mimeType":"application/pdf","sizeBytes":102400}]',
      createdAt: now,
      updatedAt: now,
    })
  );

  const replyRef = convRef.collection("messages").doc("msg_002");
  await assertSucceeds(
    replyRef.set({
      userId: "alice",
      conversationId: "conv_001",
      role: "model",
      text: "Here is the summary...",
      modelId: "gemini-3.5-flash-lite",
      status: "STOPPED_PARTIAL",
      usedFailover: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(convRef.collection("messages").get());
  await assertSucceeds(msgRef.delete());
  await assertSucceeds(replyRef.delete());
  await assertSucceeds(convRef.delete());
});

test("cross-user access to conversations and messages is strictly denied", async () => {
  const aliceDb = dbFor("alice");
  const bobDb = dbFor("bob");
  const now = new Date(Date.now() - 1000);
  const convRef = aliceDb.collection("users").doc("alice").collection("conversations").doc("conv_priv");

  await assertSucceeds(
    convRef.set({
      userId: "alice",
      title: "Private Research",
      modelId: "gemini-4-hydrogen",
      lastMessagePreview: "Confidential",
      messageCount: 1,
      temperature: 1.0,
      topP: 0.95,
      topK: 40,
      maxOutputTokens: 8192,
      thinkingLevel: "LOW",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    convRef.collection("messages").doc("m1").set({
      userId: "alice",
      conversationId: "conv_priv",
      role: "user",
      text: "Secret notes",
      modelId: "gemini-4-hydrogen",
      status: "COMPLETED",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection("users").doc("alice").collection("conversations").get());
  await assertFails(
    bobDb.collection("users").doc("alice").collection("conversations").doc("conv_priv").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc("alice")
      .collection("conversations")
      .doc("conv_priv")
      .collection("messages")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc("alice")
      .collection("conversations")
      .doc("conv_priv")
      .collection("messages")
      .doc("m1")
      .delete()
  );
});

test("invalid temperature, thinkingLevel, message role, or immutable role tampering are rejected", async () => {
  const db = dbFor("alice");
  const now = new Date(Date.now() - 1000);
  const convCol = db.collection("users").doc("alice").collection("conversations");

  // Temperature out of bounds (> 2.0)
  await assertFails(
    convCol.doc("bad_temp").set({
      userId: "alice",
      title: "Bad Temp",
      modelId: "gemini-4-hydrogen",
      lastMessagePreview: "",
      messageCount: 0,
      temperature: 3.5,
      topP: 0.95,
      topK: 40,
      maxOutputTokens: 8192,
      thinkingLevel: "LOW",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Invalid thinkingLevel
  await assertFails(
    convCol.doc("bad_think").set({
      userId: "alice",
      title: "Bad Think",
      modelId: "gemini-4-hydrogen",
      lastMessagePreview: "",
      messageCount: 0,
      temperature: 1.0,
      topP: 0.95,
      topK: 40,
      maxOutputTokens: 8192,
      thinkingLevel: "XHIGH",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid conversation + invalid message role
  await assertSucceeds(
    convCol.doc("conv_ok").set({
      userId: "alice",
      title: "Valid Conv",
      modelId: "gemini-4-hydrogen",
      lastMessagePreview: "",
      messageCount: 0,
      temperature: 1.0,
      topP: 0.95,
      topK: 40,
      maxOutputTokens: 8192,
      thinkingLevel: "LOW",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(
    convCol.doc("conv_ok").collection("messages").doc("bad_role").set({
      userId: "alice",
      conversationId: "conv_ok",
      role: "system_admin",
      text: "Hijack",
      modelId: "gemini-4-hydrogen",
      status: "COMPLETED",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Create valid message, then reject role tampering
  const mRef = convCol.doc("conv_ok").collection("messages").doc("msg_valid");
  await assertSucceeds(
    mRef.set({
      userId: "alice",
      conversationId: "conv_ok",
      role: "user",
      text: "Hello",
      modelId: "gemini-4-hydrogen",
      status: "COMPLETED",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    mRef.update({
      role: "model",
      updatedAt: new Date(),
    })
  );
});

test("default deny blocks arbitrary root collections", async () => {
  const db = dbFor("alice");
  await assertFails(db.collection("conversations").doc("c1").set({ title: "leaked" }));
  await assertFails(db.collection("conversations").doc("c1").get());
  await assertFails(db.collection("audioSessions").doc("s1").set({ title: "leaked" }));
});

test("owner can create, update, read, and delete audioSessions and voicePreferences", async () => {
  const db = dbFor("alice");
  const now = new Date(Date.now() - 1000);
  const sessionRef = db.collection("users").doc("alice").collection("audioSessions").doc("live_001");

  await assertSucceeds(
    sessionRef.set({
      userId: "alice",
      sessionType: "LIVE_VOICE",
      title: "Morning Brainstorm",
      modelId: "gemini-3.8-live",
      voiceName: "Kore",
      language: "fa-IR",
      durationSeconds: 95,
      transcriptJson: '[{"speaker":"user","text":"سلام"}]',
      audioSavedToCloud: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    sessionRef.update({
      title: "Renamed Live Session",
      updatedAt: new Date(),
    })
  );

  // Immutable sessionType cannot be tampered
  await assertFails(
    sessionRef.update({
      sessionType: "TTS_SINGLE",
      updatedAt: new Date(),
    })
  );

  const voiceRef = db.collection("users").doc("alice").collection("voicePreferences").doc("Kore");
  await assertSucceeds(
    voiceRef.set({
      userId: "alice",
      voiceName: "Kore",
      favorite: true,
      defaultVoice: true,
      preferredLanguage: "fa-IR",
      speechStyle: "Warm and natural",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(voiceRef.get());
  await assertSucceeds(sessionRef.delete());
  await assertSucceeds(voiceRef.delete());
});

test("cross-user and invalid audioSessions are rejected", async () => {
  const aliceDb = dbFor("alice");
  const bobDb = dbFor("bob");
  const now = new Date(Date.now() - 1000);
  const sessionRef = aliceDb.collection("users").doc("alice").collection("audioSessions").doc("tts_001");

  await assertSucceeds(
    sessionRef.set({
      userId: "alice",
      sessionType: "TTS_DIALOGUE",
      title: "Podcast Intro",
      modelId: "gemini-3.8-flash-tts",
      voiceName: "Kore",
      secondaryVoiceName: "Puck",
      language: "en-US",
      durationSeconds: 24,
      resultText: "Host: Welcome! Guest: Thanks!",
      audioSavedToCloud: true,
      storagePath: "users/alice/audio_files/tts_001/output.wav",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection("users").doc("alice").collection("audioSessions").get());
  await assertFails(bobDb.collection("users").doc("alice").collection("audioSessions").doc("tts_001").delete());

  // Invalid sessionType rejected
  await assertFails(
    aliceDb.collection("users").doc("alice").collection("audioSessions").doc("bad_type").set({
      userId: "alice",
      sessionType: "FAKE_TYPE",
      title: "Bad",
      modelId: "gemini-3.8-live",
      language: "en-US",
      durationSeconds: 10,
      audioSavedToCloud: false,
      createdAt: now,
      updatedAt: now,
    })
  );
});

