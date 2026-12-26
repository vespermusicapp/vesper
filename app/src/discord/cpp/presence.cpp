#include <jni.h>
#include <memory>
#include <string>
#include <cstdint>
#include <chrono>
#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

namespace {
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
        client = std::make_unique<discordpp::Client>();
        client->SetApplicationId(appId);
        const auto request = ++authGeneration;
        authStatus = 1;
        tokenExpiry = Clock::time_point::max();
        client->SetStatusChangedCallback([request](auto status, auto error, int32_t) {
            if (!currentAuth(request) || authStatus == 4) return;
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
        client->Authorize(args, [request, appId, verifier](auto result, auto code, auto redirect) {
            if (!currentAuth(request)) return;
            if (!result.Successful()) { authStatus = 4; return; }
            authStatus = 2;
            client->GetToken(appId, code, verifier.Verifier(), redirect,
                [request](auto result, auto access, auto /*refresh*/, auto type, int32_t expires, auto /*scope*/) {
                    if (!currentAuth(request)) return;
                    if (!result.Successful() || access.empty() || expires <= 0) { authStatus = 4; return; }
                    tokenExpiry = Clock::now() + std::chrono::seconds(expires);
                    client->UpdateToken(type, access, [request](auto result) {
                        if (!currentAuth(request)) return;
                        if (!result.Successful()) { authStatus = 4; return; }
                        client->Connect();
                    });
                });
        });
        resultStatus = 0;
        return JNI_TRUE;
    } catch (...) { ++authGeneration; client.reset(); authStatus = 4; return JNI_FALSE; }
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
        client->UpdateRichPresence(activity, [request](const discordpp::ClientResult& result) {
            if (request == generation) resultStatus = result.Successful() ? 1 : -1;
        });
        return JNI_TRUE;
    } catch (...) { return JNI_FALSE; }
}

extern "C" JNIEXPORT void JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeClear(JNIEnv*, jobject) {
    ++generation;
    try { if (client) client->ClearRichPresence(); } catch (...) {}
}

extern "C" JNIEXPORT jint JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativePump(JNIEnv*, jobject) {
    try {
        if (client) discordpp::RunCallbacks();
        if (Clock::now() >= tokenExpiry) authStatus = 4;
        int status = resultStatus;
        resultStatus = 0;
        return status;
    } catch (...) { return -1; }
}

extern "C" JNIEXPORT void JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeClose(JNIEnv*, jobject) {
    ++generation;
    ++authGeneration;
    try {
        if (client) {
            if (authStatus == 1) client->AbortAuthorize();
            if (authStatus == 3) client->ClearRichPresence();
            client->Disconnect();
            discordpp::RunCallbacks();
        }
    } catch (...) {}
    client.reset();
    authStatus = 0;
    tokenExpiry = Clock::time_point::max();
    resultStatus = 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeAuthStatus(JNIEnv*, jobject) {
    return authStatus;
}
