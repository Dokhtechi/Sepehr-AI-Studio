const { readFileSync } = require("node:fs");
const test = require("node:test");
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");

const PROJECT_ID = "gen-lang-client-0767520057";
const BUCKET = "gen-lang-client-0767520057.firebasestorage.app";

let testEnv;

test.before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    storage: {
      rules: readFileSync("storage.rules", "utf8"),
      host: "127.0.0.1",
      port: 9199,
    },
  });
});

test.after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

test.beforeEach(async () => {
  await testEnv.clearStorage();
});

function storageFor(uid) {
  const ctx = uid ? testEnv.authenticatedContext(uid) : testEnv.unauthenticatedContext();
  return ctx.storage(`gs://${BUCKET}`);
}

test("unauthenticated users cannot read or write audio files or chat attachments", async () => {
  const anon = storageFor(null);
  const wavBytes = new Uint8Array([0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00]);
  await assertFails(
    anon.ref("users/alice/audio_files/tts_001/output.wav").put(wavBytes, { contentType: "audio/wav" })
  );
  await assertFails(anon.ref("users/alice/audio_files/tts_001/output.wav").getDownloadURL());
  await assertFails(
    anon.ref("users/alice/chat_attachments/conv_1/doc.pdf").put(wavBytes, { contentType: "application/pdf" })
  );
});

test("owner can upload, read, and delete valid audio WAV file under own user path", async () => {
  const alice = storageFor("alice");
  const wavBytes = new Uint8Array([0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00]);
  const ref = alice.ref("users/alice/audio_files/tts_001/output.wav");

  await assertSucceeds(ref.put(wavBytes, { contentType: "audio/wav" }));
  await assertSucceeds(ref.getMetadata());
  await assertSucceeds(ref.delete());
});

test("cross-user access (read, write, overwrite, delete) to another user's audio and attachments is strictly denied", async () => {
  const alice = storageFor("alice");
  const bob = storageFor("bob");
  const wavBytes = new Uint8Array([0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00]);

  const aliceAudioRef = alice.ref("users/alice/audio_files/live_001/output.wav");
  await assertSucceeds(aliceAudioRef.put(wavBytes, { contentType: "audio/wav" }));

  const aliceChatRef = alice.ref("users/alice/chat_attachments/conv_1/notes.txt");
  await assertSucceeds(aliceChatRef.put(wavBytes, { contentType: "text/plain" }));

  // Bob cannot read, overwrite, or delete Alice's audio file
  await assertFails(bob.ref("users/alice/audio_files/live_001/output.wav").getMetadata());
  await assertFails(bob.ref("users/alice/audio_files/live_001/output.wav").getDownloadURL());
  await assertFails(
    bob.ref("users/alice/audio_files/live_001/output.wav").put(wavBytes, { contentType: "audio/wav" })
  );
  await assertFails(bob.ref("users/alice/audio_files/live_001/output.wav").delete());

  // Bob cannot read or delete Alice's chat attachment
  await assertFails(bob.ref("users/alice/chat_attachments/conv_1/notes.txt").getMetadata());
  await assertFails(bob.ref("users/alice/chat_attachments/conv_1/notes.txt").delete());
});

test("non-audio MIME types in audio_files and arbitrary root paths are strictly denied", async () => {
  const alice = storageFor("alice");
  const payload = new Uint8Array([0x48, 0x65, 0x6c, 0x6c, 0x6f]);

  // Non-audio MIME rejected in audio_files
  await assertFails(
    alice.ref("users/alice/audio_files/tts_002/malware.exe").put(payload, {
      contentType: "application/x-msdownload",
    })
  );
  await assertFails(
    alice.ref("users/alice/audio_files/tts_002/page.html").put(payload, {
      contentType: "text/html",
    })
  );

  // Arbitrary root paths blocked by default deny
  await assertFails(alice.ref("audio_files/public.wav").put(payload, { contentType: "audio/wav" }));
  await assertFails(alice.ref("public/file.txt").put(payload, { contentType: "text/plain" }));
});
