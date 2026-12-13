<!-- coderabbit-ai-generated:v1 -->

# On-device text assistant

The VSCode screen opens **مدل آفلاین روی گوشی** from the assistant card.
<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:fe8b23e66fd33dda0c71a89bf4f54dec3595560055df2f11d8cb8d338229ab44 -->

Choose one of the pinned Q4_K_M models and select the downloaded file from Android's file picker. The app verifies the publisher digest and keeps the verified copy in app private storage. You can copy the model to the phone without internet, and delete the original file after import. The download and the app copy need separate disk space during import.

| Model | File size | Free memory required to start |
| --- | ---: | ---: |
| [Qwen2.5-0.5B-Instruct](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf) | 491 MB | 768 MiB |
| [Qwen2.5-1.5B-Instruct](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/91cad51170dc346986eccefdc2dd33a9da36ead9/qwen2.5-1.5b-instruct-q4_k_m.gguf) | 1.12 GB | 1.75 GiB |
| [Qwen3-4B](https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/bc640142c66e1fdd12af0bd68f40445458f3869b/Qwen3-4B-Q4_K_M.gguf) | 2.50 GB | 3.5 GiB |

These thresholds are guards, not measurements of peak RAM or guarantees about performance. If a larger model runs slowly or Android reports low memory, select a smaller model. Qwen3 uses the model publisher's `/no_think` mode so the 128-token output limit can be used for the answer. Existing installations of the 0.5B model can still use the same file.

<!-- /coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:78fabd0d53e3bc05071358b8cda90cc2d008ccbcf9dce61b34676ba65ec1f85c -->

Once imported, inference runs in the app process on ARM64 CPU and requires no connection or API key. Each request is independent. The offline panel accepts text prompts and returns text. Text and attachments sent through a configured online connection are a separate workflow.

An installed model can be exported with **ساخت کپی فشردهٔ مدل**. Choose a destination in the Android file picker. To restore it, select the resulting gzip file with **انتخاب فایل مدل یا کپی فشرده**. The app checks the original model size and SHA-256 both when exporting and restoring. Failed exports may leave a partial file if the document provider cannot delete it. The restored model requires its full uncompressed disk space for inference, in addition to any retained compressed copy. On a host, gzip level 6 reduced the 2,497,280,256-byte Qwen3-4B file to 2,425,307,045 bytes; savings and speed on a phone can vary.

<!-- /coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:e6cc201c5c778e3b21a0537db346d357cfef73105f14ee7dec46b52bbf62f108 -->

## Split compressed model

`bash tools/create-qwen3-parts.sh /path/to/Qwen3-4B-Q4_K_M.gguf /path/to/new-parts-directory` verifies the pinned publisher model, compresses it with gzip, splits the stream into 50 MiB numbered parts (the last can be smaller), and verifies the reconstructed SHA-256. It refuses an existing output directory. Splitting helps transfer individual files; the combined download remains around 2.43 GB.

To import the parts on the phone, select Qwen3-4B in **مدل آفلاین روی گوشی**, choose **انتخاب همهٔ قسمت‌های مدل**, then select every `Qwen3-4B-Q4_K_M.gguf.gz.partNNN` file from one set at once. The app orders them, reconstructs and checks the original model. Keep the original names and provide enough storage for the complete 2.50 GB model in addition to the parts. A missing, corrupted or mixed set is rejected without replacing an installed model. The app executes the reconstructed model file; it does not infer directly from the fragments.

## Building and verifying

<!-- /coderabbit-ai-generated:v1 -->

Use the repository APK workflow. CMake fetches the pinned source archive at build time and verifies its SHA-256. The engine is bundled on ARM64; weights are imported separately.

To smoke test inference on a host with JDK 21 and CMake, download the verified model and run from the repository root:

```bash
cmake -S manager/src/main/cpp/offline -B /tmp/ax-offline-host -DCMAKE_BUILD_TYPE=Release
cmake --build /tmp/ax-offline-host --target ax_offline -j 2
javac -d /tmp/ax-offline-host manager/src/main/java/frb/axeron/manager/ai/OfflineInference.java tests/OfflineInferenceSmoke.java
java -Djava.library.path=/tmp/ax-offline-host -cp /tmp/ax-offline-host OfflineInferenceSmoke /path/to/qwen2.5-0.5b-instruct-q4_k_m.gguf
```

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:1f79c22eee1bdfd527fc1ad3cc3ccabb140cf5f36ac617f5d4da30cbf6104322 -->

On an ARM64 phone, try importing an incomplete copy and check that it is rejected. Import the official file, enable airplane mode, then ask the assistant a short question. Host inference does not measure Android latency, memory pressure or battery use.

<!-- /coderabbit-ai-generated:v1 -->
