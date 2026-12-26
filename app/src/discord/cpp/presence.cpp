#include <jni.h>
#include <android/log.h>
#include <memory>
#include <string>
#include <cstdint>
#include <chrono>
#include <algorithm>
#include <cctype>
#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

namespace {
constexpr char logTag[] = "VesperDiscord";
void logEvent(const char* stage) {
    __android_log_print(ANDROID_LOG_INFO, logTag, "%s", stage);
}
// Android playback estimates are in milliseconds; ActivityTimestamps expects Unix seconds.
constexpr uint64_t unixSeconds(jlong millis) {
    return millis > 0 ? static_cast<uint64_t>(millis / 1000) : 0;
}
static_assert(unixSeconds(1798266689402LL) == 1798266689ULL);
static_assert(unixSeconds(-1) == 0);
static_assert(unixSeconds(0) == 0);

void logResult(const char* stage, const discordpp::ClientResult& result) {
    const auto type = result.Type();
    const bool http = type == discordpp::ErrorType::HTTPError;
    // Never log SDK error messages, response bodies, URLs, tokens or metadata.
    __android_log_print(result.Successful() ? ANDROID_LOG_INFO : ANDROID_LOG_WARN,
        logTag, "%s success=%d type=%d http=%d error_code=%d retryable=%d", stage,
        result.Successful(), static_cast<int>(type),
        http ? static_cast<int>(result.Status()) : 0,
        http ? result.ErrorCode() : 0, result.Retryable());
    if (type == discordpp::ErrorType::ValidationError) {
        // Inspect locally, emitting only an allowlisted category, never the SDK message.
        auto message = result.Error();
        std::transform(message.begin(), message.end(), message.begin(),
            [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
        const auto has = [&message](const char* term) { return message.find(term) != std::string::npos; };
        const char* reason = "other";
        if (has("timestamp") || has("unix") || has("start time") || has("end time")) reason = "timestamps";
        else if (has("activity type") || has("activitytype") || has("listening")) reason = "activity_type";
        else if (has("asset") || has("image")) reason = "assets";
        else if (has("details")) reason = "details";
        else if (has("state")) reason = "state";
        else if (has("permission") || has("scope")) reason = "permission";
        else if (has("name")) reason = "name";
        else if (has("length") || has("characters")) reason = "length";
        __android_log_print(ANDROID_LOG_WARN, logTag, "%s validation_category=%s", stage, reason);
    }
}
std::unique_ptr<discordpp::Client> client;
int resultStatus = 0;
uint64_t generation = 0;
uint64_t authGeneration = 0;
// 0 disconnected, 1 authorization, 2 connecting, 3 ready, 4 failed.
int authStatus = 0;
std::string pendingRefresh;
using Clock = std::chrono::steady_clock;
Clock::time_point tokenExpiry = Clock::time_point::max();
bool currentAuth(uint64_t request) { return client && request == authGeneration; }
std::string utf8(JNIEnv* env, jbyteArray data) {
    const auto size = env->GetArrayLength(data);
    std::string value(static_cast<size_t>(size), '\0');
    if (size) env->GetByteArrayRegion(data, 0, size, reinterpret_cast<jbyte*>(value.data()));
    return value;
}
jbyteArray bytes(JNIEnv* env, const std::string& value) {
    if (value.empty()) return nullptr;
    auto out = env->NewByteArray(static_cast<jsize>(value.size()));
    if (out) env->SetByteArrayRegion(out, 0, static_cast<jsize>(value.size()), reinterpret_cast<const jbyte*>(value.data()));
    return out;
}
void acceptToken(uint64_t request, const discordpp::ClientResult& result, const std::string& access,
                 const std::string& refresh, discordpp::AuthorizationTokenType type, int32_t expires, bool restoring) {
    if (!currentAuth(request)) return;
    logResult(restoring ? "oauth_refresh_result" : "oauth_token_exchange_result", result);
    if (!result.Successful() || access.empty() || expires <= 0) {
        const auto code = result.Type() == discordpp::ErrorType::HTTPError ? static_cast<int>(result.Status()) : 0;
        authStatus = restoring && (code == 400 || code == 401 || code == 403) ? 5 : 4;
        return;
    }
    pendingRefresh = refresh;
    tokenExpiry = Clock::now() + std::chrono::seconds(expires);
    logEvent("sdk_update_token_start");
    client->UpdateToken(type, access, [request](auto result) {
        if (!currentAuth(request)) return;
        logResult("sdk_update_token_result", result);
        if (!result.Successful()) { authStatus = 4; return; }
        logEvent("sdk_connect_start");
        client->Connect();
    });
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeStart(JNIEnv* env, jobject, jstring id, jbyteArray refreshToken) {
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
        authStatus = refreshToken ? 2 : 1;
        pendingRefresh.clear();
        tokenExpiry = Clock::time_point::max();
        client->SetStatusChangedCallback([request](auto status, auto error, int32_t detail) {
            if (!currentAuth(request) || authStatus >= 4) return;
            __android_log_print(ANDROID_LOG_INFO, logTag,
                "sdk_connection status=%d error=%d detail=%d",
                static_cast<int>(status), static_cast<int>(error), detail);
            using Status = discordpp::Client::Status;
            if (status == Status::Ready) authStatus = 3;
            else if (status == Status::Disconnected && authStatus != 1) authStatus = 4;
            else if (authStatus != 1) authStatus = 2;
        });
        if (refreshToken) {
            logEvent("oauth_refresh_start");
            client->RefreshToken(appId, utf8(env, refreshToken), [request](auto result, auto access, auto refresh, auto type, int32_t expires, auto /*scope*/) {
                acceptToken(request, result, access, refresh, type, expires, true);
            });
            return JNI_TRUE;
        }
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
                [request](auto result, auto access, auto refresh, auto type, int32_t expires, auto /*scope*/) {
                    acceptToken(request, result, access, refresh, type, expires, false);
                });
        });
        resultStatus = 0;
        return JNI_TRUE;
    } catch (...) { logEvent("native_start_exception"); ++authGeneration; client.reset(); authStatus = 4; return JNI_FALSE; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativePublish(JNIEnv* env, jobject,
 jbyteArray title, jbyteArray artist, jlong start, jlong end, jbyteArray artwork) {
    try {
        if (!client || authStatus != 3) return JNI_FALSE;
        discordpp::Activity activity;
        activity.SetType(discordpp::ActivityTypes::Listening);
        activity.SetDetails(utf8(env, title));
        const auto artistName = utf8(env, artist);
        if (!artistName.empty()) activity.SetState(artistName);
        // Kotlin permits only explicitly opted-in, public thumbnail URLs.
        const auto art = utf8(env, artwork);
        if (!art.empty()) {
            discordpp::ActivityAssets assets;
            assets.SetLargeImage(art);
            activity.SetAssets(assets);
        }
        const auto startSeconds = unixSeconds(start);
        const auto endSeconds = unixSeconds(end);
        if (startSeconds > 0 && endSeconds > startSeconds) {
            discordpp::ActivityTimestamps timestamps;
            timestamps.SetStart(startSeconds);
            timestamps.SetEnd(endSeconds);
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
        if (Clock::now() >= tokenExpiry && authStatus < 4) { logEvent("oauth_session_expired"); authStatus = 4; }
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
    pendingRefresh.clear();
    authStatus = 0;
    tokenExpiry = Clock::time_point::max();
    resultStatus = 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeAuthStatus(JNIEnv*, jobject) {
    return authStatus;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeTakeRefreshToken(JNIEnv* env, jobject) {
    auto value = bytes(env, pendingRefresh);
    pendingRefresh.clear();
    return value;
}
extern "C" JNIEXPORT jbyteArray JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeUsername(JNIEnv* env, jobject) {
    try {
        if (client && authStatus == 3) {
            auto user = client->GetCurrentUserV2();
            if (user) return bytes(env, user->Username());
        }
    } catch (...) { logEvent("sdk_profile_unavailable"); }
    return nullptr;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeAvatar(JNIEnv* env, jobject) {
    try {
        if (client && authStatus == 3) {
            auto user = client->GetCurrentUserV2();
            if (user) return bytes(env, user->AvatarUrl(discordpp::UserHandle::AvatarType::Png, discordpp::UserHandle::AvatarType::Png));
        }
    } catch (...) { logEvent("sdk_avatar_unavailable"); }
    return nullptr;
}
