#include <jni.h>
#include <transcribe.h>

#include <algorithm>
#include <cmath>
#include <cstring>
#include <memory>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

namespace {
struct Engine {
    transcribe_model* model = nullptr;
    transcribe_session* session = nullptr;
    std::string language = "en";
    transcribe_transcript_style transcript_style = TRANSCRIBE_TRANSCRIPT_STYLE_DEFAULT;
    ~Engine() {
        transcribe_session_free(session);
        transcribe_model_free(model);
    }
};

// Kotlin's single inference executor owns every access, including teardown.
std::unique_ptr<Engine> engine;

void check(transcribe_status status) {
    if (status != TRANSCRIBE_OK) {
        throw std::runtime_error(transcribe_status_string(status));
    }
}

void fail(JNIEnv* env, const char* message) {
    if (!env->ExceptionCheck()) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
    }
}
}

extern "C" JNIEXPORT void JNICALL
Java_dev_mynah_app_NativeSpeech_load(JNIEnv* env, jobject, jstring path) {
    try {
        const char* raw = env->GetStringUTFChars(path, nullptr);
        if (!raw) return;
        const std::string file(raw);
        env->ReleaseStringUTFChars(path, raw);
        engine.reset();
        auto next = std::make_unique<Engine>();
        transcribe_model_load_params load;
        transcribe_model_load_params_init(&load);
        load.backend = TRANSCRIBE_BACKEND_CPU;
        check(transcribe_model_load_file(file.c_str(), &load, &next->model));
        transcribe_capabilities caps;
        transcribe_capabilities_init(&caps);
        check(transcribe_model_get_capabilities(next->model, &caps));
        for (int i = 0; i < caps.n_languages; ++i) {
            if (std::strcmp(caps.languages[i], "en") == 0) {
                next->language = "en";
                break;
            }
            if (std::strncmp(caps.languages[i], "en-", 3) == 0) {
                next->language = caps.languages[i];
            }
        }
        if (transcribe_model_supports(next->model, TRANSCRIBE_FEATURE_TRANSCRIPT_STYLE)) {
            next->transcript_style = TRANSCRIBE_TRANSCRIPT_STYLE_CLEAN;
        }
        transcribe_session_params params;
        transcribe_session_params_init(&params);
        params.n_threads = std::clamp(static_cast<int>(std::thread::hardware_concurrency()), 1, 4);
        check(transcribe_session_init(next->model, &params, &next->session));
        engine = std::move(next);
    } catch (const std::exception& error) {
        fail(env, error.what());
    } catch (...) {
        fail(env, "Native model load failed");
    }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_mynah_app_NativeSpeech_transcribe(JNIEnv* env, jobject, jfloatArray input) {
    try {
        if (!engine) throw std::runtime_error("Load a model first");
        const auto count = env->GetArrayLength(input);
        if (count <= 0 || count > 16000 * 60) throw std::runtime_error("Expected 0-60 seconds of audio");
        std::vector<float> pcm(count);
        env->GetFloatArrayRegion(input, 0, count, pcm.data());
        if (env->ExceptionCheck()) return nullptr;
        for (const auto sample : pcm) {
            if (!std::isfinite(sample)) throw std::runtime_error("Invalid audio sample");
        }
        transcribe_run_params params;
        transcribe_run_params_init(&params);
        params.language = engine->language.c_str();
        params.timestamps = TRANSCRIBE_TIMESTAMPS_NONE;
        params.transcript_style = engine->transcript_style;
        check(transcribe_run(engine->session, pcm.data(), count, &params));
        const auto* text = transcribe_full_text(engine->session);
        if (!text) throw std::runtime_error("Native engine returned no transcript");
        const auto length = static_cast<jsize>(std::strlen(text));
        // Return UTF-8 bytes. JNI NewStringUTF expects modified UTF-8, not model output.
        const auto result = env->NewByteArray(length);
        if (result) env->SetByteArrayRegion(result, 0, length, reinterpret_cast<const jbyte*>(text));
        return result;
    } catch (const std::exception& error) {
        fail(env, error.what());
    } catch (...) {
        fail(env, "Native transcription failed");
    }
    return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_mynah_app_NativeSpeech_unload(JNIEnv*, jobject) {
    engine.reset();
}
