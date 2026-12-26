#include <jni.h>
#include <memory>
#include <string>
#include <cstdint>
#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

namespace {
std::unique_ptr<discordpp::Client> client;
int resultStatus = 0;
uint64_t generation = 0;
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
        resultStatus = 0;
        return JNI_TRUE;
    } catch (...) { client.reset(); return JNI_FALSE; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativePublish(JNIEnv* env, jobject,
 jbyteArray title, jbyteArray artist, jlong start, jlong end) {
    try {
        if (!client) return JNI_FALSE;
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
        int status = resultStatus;
        resultStatus = 0;
        return status;
    } catch (...) { return -1; }
}

extern "C" JNIEXPORT void JNICALL
Java_in_nishantapps_vesper_integration_discord_DiscordNative_nativeClose(JNIEnv*, jobject) {
    ++generation;
    try { if (client) discordpp::RunCallbacks(); } catch (...) {}
    client.reset();
    resultStatus = 0;
}
