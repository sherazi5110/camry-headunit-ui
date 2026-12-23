// llm_core.cpp - see llm_core.h. Written against llama.cpp b13639 (pinned in CMakeLists.txt).
#include "llm_core.h"

#include <algorithm>
#include <mutex>
#include <vector>

#include "llama.h"

#if defined(__GNUC__)
#pragma GCC diagnostic ignored "-Wdeprecated-declarations"  // llama_batch_get_one / llama_decode: still supported
#endif

namespace llmcore {

static std::once_flag g_backend_once;

static void quiet_log(enum ggml_log_level level, const char *text, void *) {
#ifdef LLMCORE_VERBOSE
    fputs(text, stderr);
#else
    (void) level;
    (void) text;
#endif
}

Session *load(const LoadParams &p, std::string &err) {
    std::call_once(g_backend_once, [] {
        llama_log_set(quiet_log, nullptr);
        llama_backend_init();
    });

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    // "use_mmap = false" in this llama.cpp version is load_mode = NONE.
    mp.load_mode = p.use_mmap ? LLAMA_LOAD_MODE_MMAP : LLAMA_LOAD_MODE_NONE;

    llama_model *model = llama_model_load_from_file(p.model_path.c_str(), mp);
    if (!model) {
        err = "could not load model: " + p.model_path;
        return nullptr;
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) p.n_ctx;
    cp.n_batch = 256;
    cp.n_ubatch = 32;                 // small physical batch = small compute buffer
    cp.n_seq_max = 1;
    cp.n_threads = p.n_threads;
    cp.n_threads_batch = p.n_threads;
    cp.no_perf = true;

    llama_context *ctx = llama_init_from_model(model, cp);
    if (!ctx) {
        llama_model_free(model);
        err = "could not create context";
        return nullptr;
    }
    auto *s = new Session();
    s->model = model;
    s->ctx = ctx;
    s->n_ctx = (int) llama_n_ctx(ctx);
    s->n_batch = (int) llama_n_batch(ctx);
    return s;
}

static std::vector<llama_token> tokenize(const llama_vocab *vocab, const std::string &text) {
    int n = -llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), nullptr, 0, true, true);
    std::vector<llama_token> toks(std::max(n, 0));
    if (n > 0) {
        llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), toks.data(), n, true, true);
    }
    return toks;
}

int count_tokens(Session *s, const std::string &prompt) {
    if (!s) return -1;
    return (int) tokenize(llama_model_get_vocab(s->model), prompt).size();
}

std::string generate(Session *s, const std::string &prompt, const SampleParams &sp, std::string &err,
                     const std::function<bool(const std::string &)> &on_text) {
    std::string out;
    if (!s) {
        err = "no session";
        return out;
    }
    s->cancel = false;
    const llama_vocab *vocab = llama_model_get_vocab(s->model);
    llama_memory_t mem = llama_get_memory(s->ctx);

    std::vector<llama_token> toks = tokenize(vocab, prompt);
    const int n_prompt = (int) toks.size();
    if (n_prompt == 0 || n_prompt + 8 > s->n_ctx) {
        err = "prompt too long for n_ctx (" + std::to_string(n_prompt) + " tokens)";
        return out;
    }
    const int budget = std::min(sp.max_tokens, s->n_ctx - n_prompt - 1);

    // Reuse the KV cache for the part of the prompt that is the same as last time.
    int keep = 0;
    while (keep < (int) s->cached.size() && keep < n_prompt - 1 && s->cached[keep] == toks[keep]) keep++;
    if (!llama_memory_seq_rm(mem, 0, keep, -1)) {
        llama_memory_clear(mem, true);
        keep = 0;
    }
    s->cached.assign(toks.begin(), toks.begin() + keep);

    // penalties -> top_k -> min_p -> temperature -> random pick (same order as llama.cpp's own sampler)
    llama_sampler *chain = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(chain, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), sp.repeat_last_n,
                                                                sp.repeat_penalty, 0.0f, 0.0f));
    llama_sampler_chain_add(chain, llama_sampler_init_top_k(sp.top_k));
    llama_sampler_chain_add(chain, llama_sampler_init_min_p(sp.min_p, 1));
    llama_sampler_chain_add(chain, llama_sampler_init_temp(sp.temperature));
    llama_sampler_chain_add(chain, llama_sampler_init_dist(sp.seed));

    for (int at = keep; at < n_prompt && !s->cancel.load();) {
        int n = std::min(s->n_batch, n_prompt - at);
        if (llama_decode(s->ctx, llama_batch_get_one(toks.data() + at, n)) != 0) {
            llama_sampler_free(chain);
            llama_memory_clear(mem, true);
            s->cached.clear();
            err = "decode failed (prompt)";
            return out;
        }
        s->cached.insert(s->cached.end(), toks.begin() + at, toks.begin() + at + n);
        at += n;
    }
    if (s->cancel.load()) {
        llama_sampler_free(chain);
        return out;
    }

    char piece[256];
    for (int i = 0; i < budget && !s->cancel.load(); ++i) {
        llama_token tok = llama_sampler_sample(chain, s->ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        int n = llama_token_to_piece(vocab, tok, piece, sizeof(piece), 0, false);
        if (n > 0) out.append(piece, n);
        if (out.find("\n\n") != std::string::npos || out.find("<|im_") != std::string::npos) break;
        if (llama_decode(s->ctx, llama_batch_get_one(&tok, 1)) != 0) {
            llama_memory_clear(mem, true);
            s->cached.clear();
            err = "decode failed (reply)";
            break;
        }
        s->cached.push_back(tok);
        if (on_text && !on_text(out)) break;
    }
    llama_sampler_free(chain);

    size_t cut = std::min(out.find("<|im_"), out.find("\n\n"));
    if (cut != std::string::npos) out.resize(cut);
    return out;
}

void free_session(Session *s) {
    if (!s) return;
    if (s->ctx) llama_free(s->ctx);      // KV cache + compute buffers
    if (s->model) llama_model_free(s->model);  // weights
    delete s;
}

}  // namespace llmcore
