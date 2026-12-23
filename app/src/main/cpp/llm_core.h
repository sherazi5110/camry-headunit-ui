// llm_core.h - the whole llama.cpp lifecycle the companion needs, in plain C++.
// load -> generate a few short lines -> free. No JNI here, so it can be tested on a PC.
#pragma once

#include <atomic>
#include <cstdint>
#include <string>

struct llama_model;
struct llama_context;

namespace llmcore {

struct LoadParams {
    std::string model_path;
    int n_ctx = 128;       // prompt + reply
    int n_threads = 2;     // 2 keeps the head unit UI smooth and cool
    bool use_mmap = false; // false: weights copied into RAM (predictable); true: paged from flash
};

struct SampleParams {
    int max_tokens = 80;
    float temperature = 0.85f;
    float repeat_penalty = 1.2f;
    int repeat_last_n = 64;
    float min_p = 0.08f;
    int top_k = 40;
    uint32_t seed = 0;
};

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    int n_ctx = 0;
    std::atomic<bool> cancel{false};
};

// Returns nullptr on failure (and writes the reason to err).
Session *load(const LoadParams &p, std::string &err);

// Number of tokens the prompt takes (special tokens like <|im_start|> parsed).
int count_tokens(Session *s, const std::string &prompt);

// Generates one reply. The KV cache is cleared first, so every call is independent.
// The reply budget is cut to fit n_ctx. Stops at end-of-turn, a blank line, or max_tokens.
std::string generate(Session *s, const std::string &prompt, const SampleParams &sp, std::string &err);

// Frees the context, then the model. Safe to call with nullptr.
void free_session(Session *s);

}  // namespace llmcore
