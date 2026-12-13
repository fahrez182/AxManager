#include <jni.h>
#include "llama.h"

#include <chrono>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
constexpr int context_size = 1024;
constexpr int output_tokens = 128;
using Clock = std::chrono::steady_clock;

std::string from_bytes(JNIEnv *env, jbyteArray bytes, jsize max_length) {
    if (!bytes) throw std::runtime_error("Missing offline input");
    const auto length = env->GetArrayLength(bytes);
    if (length < 1 || length > max_length) throw std::runtime_error("Offline input length is invalid");
    std::string text(length, '\0');
    env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte *>(text.data()));
    if (text.find('\0') != std::string::npos) throw std::runtime_error("Invalid offline input");
    return text;
}

std::string generate(const std::string &path, const std::string &question) {
    static std::once_flag initialized;
    std::call_once(initialized, [] {
        llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
        llama_backend_init();
    });
    auto params = llama_model_default_params();
    params.n_gpu_layers = 0;
    std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
        llama_model_load_from_file(path.c_str(), params), llama_model_free);
    if (!model) throw std::runtime_error("Unable to load the offline model");

    const char *chat_template = llama_model_chat_template(model.get(), nullptr);
    if (!chat_template) throw std::runtime_error("Offline model has no chat template");
    const llama_chat_message message{"user", question.c_str()};
    std::vector<char> formatted(question.size() + 1024);
    const int length = llama_chat_apply_template(chat_template, &message, 1, true, formatted.data(), formatted.size());
    if (length < 1 || length > static_cast<int>(formatted.size()))
        throw std::runtime_error("Unable to format the offline prompt");

    const auto *vocab = llama_model_get_vocab(model.get());
    std::vector<llama_token> tokens(context_size - output_tokens);
    const int count = llama_tokenize(vocab, formatted.data(), length, tokens.data(), tokens.size(), true, true);
    if (count < 1) throw std::runtime_error("Offline prompt exceeds the model context");

    const auto deadline = Clock::now() + std::chrono::seconds(60);
    struct Deadline { Clock::time_point time; } limit{deadline};
    auto ctx_params = llama_context_default_params();
    ctx_params.n_ctx = context_size;
    ctx_params.n_batch = context_size;
    ctx_params.n_ubatch = 256;
    ctx_params.n_threads = 2;
    ctx_params.n_threads_batch = 2;
    std::unique_ptr<llama_context, decltype(&llama_free)> ctx(
        llama_init_from_model(model.get(), ctx_params), llama_free);
    if (!ctx) throw std::runtime_error("Not enough memory to start the offline model");
    llama_set_abort_callback(ctx.get(), [](void *data) {
        return Clock::now() >= static_cast<Deadline *>(data)->time;
    }, &limit);
    std::unique_ptr<llama_batch_ext, decltype(&llama_batch_ext_free)> batch(
        llama_batch_ext_init(ctx.get()), llama_batch_ext_free);
    std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
        llama_sampler_init_greedy(), llama_sampler_free);
    if (!batch || !sampler) throw std::runtime_error("Unable to initialize offline inference");
    auto add_token = [&](llama_token token, int pos, bool logits) {
        int index = llama_batch_ext_add_token(batch.get(), 0, token);
        if (index < 0 || !llama_batch_ext_set_pos(batch.get(), index, &pos) ||
            !llama_batch_ext_set_output_logits(batch.get(), index, logits))
            throw std::runtime_error("Unable to prepare offline tokens");
    };
    for (int i = 0; i < count; ++i) add_token(tokens[i], i, i == count - 1);

    std::string reply;
    for (int i = 0; i < output_tokens; ++i) {
        if (llama_process(ctx.get(), LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0)
            throw std::runtime_error(Clock::now() >= deadline ? "Offline inference timed out" : "Offline inference failed");
        auto next = llama_sampler_sample(sampler.get(), ctx.get(), -1);
        if (llama_vocab_is_eog(vocab, next)) break;
        char piece[512];
        const int n = llama_token_to_piece(vocab, next, piece, sizeof(piece), 0, false);
        if (n < 0) throw std::runtime_error("Unable to read offline response");
        reply.append(piece, n);
        llama_batch_ext_clear(batch.get());
        add_token(next, count + i, true);
    }
    if (reply.empty()) throw std::runtime_error("The offline model returned no text");
    return reply;
}
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_frb_axeron_manager_ai_OfflineInference_generate(JNIEnv *env, jclass, jbyteArray model_path, jbyteArray question) {
    try {
        const auto path = from_bytes(env, model_path, 4096);
        const auto input = from_bytes(env, question, 4096);
        if (env->ExceptionCheck()) return nullptr;
        const auto output = generate(path, input);
        auto result = env->NewByteArray(static_cast<jsize>(output.size()));
        if (result) env->SetByteArrayRegion(result, 0, output.size(), reinterpret_cast<const jbyte *>(output.data()));
        return result;
    } catch (const std::exception &e) {
        if (!env->ExceptionCheck()) {
            // JNI ThrowNew expects modified UTF-8. These errors are ASCII.
            env->ThrowNew(env->FindClass("java/io/IOException"), e.what());
        }
        return nullptr;
    }
}
