#include <jni.h>
#include <android/log.h>
#include <memory>
#include <string>
#include <cstdint>
#include <chrono>
#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

namespace {
constexpr char logTag[] = "VesperDiscord";
void logEvent(const char* stage) {
    __android_log_print(ANDROID_LOG_INFO, logTag, "%s", stage);
}
void logResult(const char* stage, const discordpp::ClientResult& result) {
    const auto type = result.Type();
    const bool http = type == discordpp::ErrorType::HTTPError;
    // Never log SDK error messages, response bodies, URLs, tokens or metadata.
    __android_log_print(result.Successful() ? ANDROID_LOG_INFO : ANDROID_LOG_WARN,
        logTag, "%s success=%d type=%d http=%d error_code=%d retryable=%d", stage,
        result.Successful(), static_cast<int>(type),
        http ? static_cast<int>(result.Status()) : 0,
        http ? result.ErrorCode() : 0, result.Retryable());
}
std::unique_ptr<discordpp::Client> client;
int resultStatus = 0;
uint64_t generation = 0;
uint64_t authGeneration = 0;
// 0 disconnected, 1 authorization, 2 connecting, 3 ready, 4 failed.
int authStatus = 0;
using Clock = std::chrono::steady_clock;
Clock::time_point tokenExpiry = Clock::time_point::max();
bool currentAuth(uint64_t request) { return client && request == authGeneration; }
std::string utf8(JNIEnv* env, jbyteArray data) {
    const auto size = env->GetArrayLength(data);
    std::string value(static_cast<size_t>(size), '\0');
    if (size) env->GetByteArrayRegion(data, 0, size, reinterpret_cast<jbyte*>(value.data()));
    return value;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeStart(JNIEnv* env, jobject, jstring id) {
    try {
        if (client) return JNI_TRUE;
        const char* chars = env->GetStringUTFChars(id, nullptr);
        if (!chars) return JNI_FALSE;
        std::string value(chars);
        env->ReleaseStringUTFChars(id, chars);
        const auto appId = std::stoull(value);
        if (!appId) return JNI_FALSE;
        logEvent("sdk_client_create");
        client = std::make_unique<discordpp::Client>();
        client->SetApplicationId(appId);
        const auto request = ++authGeneration;
        authStatus = 1;
        tokenExpiry = Clock::time_point::max();
        client->SetStatusChangedCallback([request](auto status, auto error, int32_t detail) {
            if (!currentAuth(request) || authStatus == 4) return;
            __android_log_print(ANDROID_LOG_INFO, logTag,
                "sdk_connection status=%d error=%d detail=%d",
                static_cast<int>(status), static_cast<int>(error), detail);
            using Status = discordpp::Client::Status;
            if (status == Status::Ready) authStatus = 3;
            else if (status == Status::Disconnected && authStatus != 1) authStatus = 4;
            else if (authStatus != 1) authStatus = 2;
        });
        auto verifier = client->CreateAuthorizationCodeVerifier();
        discordpp::AuthorizationArgs args{};
        args.SetClientId(appId);
        args.SetScopes(discordpp::Client::GetDefaultPresenceScopes());
        args.SetCodeChallenge(verifier.Challenge());
        logEvent("oauth_authorize_start");
        client->Authorize(args, [request, appId, verifier](auto result, auto code, auto redirect) {
            if (!currentAuth(request)) return;
            logResult("oauth_authorize_result", result);
            if (!result.Successful()) { authStatus = 4; return; }
            authStatus = 2;
            logEvent("oauth_token_exchange_start");
            client->GetToken(appId, code, verifier.Verifier(), redirect,
                [request](auto result, auto access, auto /*refresh*/, auto type, int32_t expires, auto /*scope*/) {
                    if (!currentAuth(request)) return;
                    logResult("oauth_token_exchange_result", result);
                    if (!result.Successful() || access.empty() || expires <= 0) {
                        logEvent("oauth_token_invalid_or_rejected");
                        authStatus = 4; return;
                    }
                    tokenExpiry = Clock::now() + std::chrono::seconds(expires);
                    logEvent("sdk_update_token_start");
                    client->UpdateToken(type, access, [request](auto result) {
                        if (!currentAuth(request)) return;
                        logResult("sdk_update_token_result", result);
                        if (!result.Successful()) { authStatus = 4; return; }
                        logEvent("sdk_connect_start");
                        client->Connect();
                    });
                });
        });
        resultStatus = 0;
        return JNI_TRUE;
    } catch (...) { logEvent("native_start_exception"); ++authGeneration; client.reset(); authStatus = 4; return JNI_FALSE; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativePublish(JNIEnv* env, jobject,
 jbyteArray title, jbyteArray artist, jlong start, jlong end) {
    try {
        if (!client || authStatus != 3) return JNI_FALSE;
        discordpp::Activity activity;
        activity.SetType(discordpp::ActivityTypes::Listening);
        activity.SetDetails(utf8(env, title));
        activity.SetState(utf8(env, artist));
        discordpp::ActivityAssets assets;
        assets.SetLargeImage("vesper");
        activity.SetAssets(assets);
        if (start > 0 && end > start) {
            discordpp::ActivityTimestamps timestamps;
            timestamps.SetStart(static_cast<uint64_t>(start));
            timestamps.SetEnd(static_cast<uint64_t>(end));
            activity.SetTimestamps(timestamps);
        }
        const auto request = ++generation;
        logEvent("presence_publish_start");
        client->UpdateRichPresence(activity, [request](const discordpp::ClientResult& result) {
            if (request == generation) {
                logResult("presence_publish_result", result);
                resultStatus = result.Successful() ? 1 : -1;
            }
        });
        return JNI_TRUE;
    } catch (...) { logEvent("presence_publish_exception"); return JNI_FALSE; }
}

extern "C" JNIEXPORT void JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeClear(JNIEnv*, jobject) {
    ++generation;
    try { if (client) { logEvent("presence_clear"); client->ClearRichPresence(); } } catch (...) { logEvent("presence_clear_exception"); }
}

extern "C" JNIEXPORT jint JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativePump(JNIEnv*, jobject) {
    try {
        if (client) discordpp::RunCallbacks();
        if (Clock::now() >= tokenExpiry && authStatus != 4) { logEvent("oauth_session_expired"); authStatus = 4; }
        int status = resultStatus;
        resultStatus = 0;
        return status;
    } catch (...) { logEvent("native_pump_exception"); authStatus = 4; return -1; }
}

extern "C" JNIEXPORT void JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeClose(JNIEnv*, jobject) {
    ++generation;
    ++authGeneration;
    try {
        if (client) {
            logEvent("sdk_session_close");
            if (authStatus == 1) client->AbortAuthorize();
            if (authStatus == 3) client->ClearRichPresence();
            client->Disconnect();
            discordpp::RunCallbacks();
        }
    } catch (...) { logEvent("sdk_close_exception"); }
    client.reset();
    authStatus = 0;
    tokenExpiry = Clock::time_point::max();
    resultStatus = 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeAuthStatus(JNIEnv*, jobject) {
    return authStatus;
}
