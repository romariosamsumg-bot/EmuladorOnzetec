/*
 * Onzetec Games: ponte Java <-> conquistas (cheevos.h). Textos vão e voltam como bytes UTF-8
 * (o JNI "UTF" modificado estraga emoji e outros caracteres de 4 bytes).
 */

#include <jni.h>
#include <mutex>
#include <string>

#include "cheevos.h"

using libretrodroid::Cheevos;

namespace {
JavaVM* vm = nullptr;
jclass bridge = nullptr;
jmethodID onServerCall = nullptr;
jmethodID onEvent = nullptr;
jmethodID onLogin = nullptr;
jmethodID onGameLoaded = nullptr;
std::once_flag initOnce;

/** Linha atual pronta para chamar o Java (prende a linha nativa se precisar). */
JNIEnv* currentEnv() {
    if (vm == nullptr) return nullptr;
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK) return env;
    if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return nullptr;
    return env;
}

jbyteArray bytes(JNIEnv* env, const std::string& text) {
    jbyteArray out = env->NewByteArray((jsize) text.size());
    if (out != nullptr && !text.empty()) env->SetByteArrayRegion(out, 0, (jsize) text.size(), reinterpret_cast<const jbyte*>(text.data()));
    return out;
}

std::string text(JNIEnv* env, jbyteArray array) {
    if (array == nullptr) return "";
    const jsize size = env->GetArrayLength(array);
    std::string out((size_t) size, '\0');
    if (size > 0) env->GetByteArrayRegion(array, 0, size, reinterpret_cast<jbyte*>(&out[0]));
    return out;
}

/** Um erro no Java nunca pode escapar para dentro do rcheevos. */
void settle(JNIEnv* env) {
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
    }
}

void callStatic(jmethodID method, const std::function<void(JNIEnv*)>& call) {
    JNIEnv* env = currentEnv();
    if (env == nullptr || bridge == nullptr || method == nullptr) return;
    env->PushLocalFrame(16);
    call(env);
    settle(env);
    env->PopLocalFrame(nullptr);
}
}

extern "C" {

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_nativeInit(JNIEnv* env, jclass cls) {
    std::call_once(initOnce, [&]() {
        env->GetJavaVM(&vm);
        bridge = (jclass) env->NewGlobalRef(cls);
        onServerCall = env->GetStaticMethodID(cls, "onServerCall", "(J[B[B[B)V");
        onEvent = env->GetStaticMethodID(cls, "onEvent", "(II[B[BI[B[B)V");
        onLogin = env->GetStaticMethodID(cls, "onLogin", "(I[B)V");
        onGameLoaded = env->GetStaticMethodID(cls, "onGameLoaded", "(I[B)V");
        settle(env);

        Cheevos::Host host;
        host.serverCall = [](uint64_t id, const std::string& url, const std::string& post, const std::string& type) {
            callStatic(onServerCall, [&](JNIEnv* e) {
                e->CallStaticVoidMethod(bridge, onServerCall, (jlong) id, bytes(e, url), bytes(e, post), bytes(e, type));
            });
        };
        host.event = [](const Cheevos::Event& event) {
            callStatic(onEvent, [&](JNIEnv* e) {
                e->CallStaticVoidMethod(bridge, onEvent, (jint) event.type, (jint) event.id, bytes(e, event.title),
                    bytes(e, event.description), (jint) event.points, bytes(e, event.imageUrl), bytes(e, event.extra));
            });
        };
        host.loginDone = [](int result, const std::string& error) {
            callStatic(onLogin, [&](JNIEnv* e) { e->CallStaticVoidMethod(bridge, onLogin, (jint) result, bytes(e, error)); });
        };
        host.gameLoaded = [](int result, const std::string& error) {
            callStatic(onGameLoaded, [&](JNIEnv* e) { e->CallStaticVoidMethod(bridge, onGameLoaded, (jint) result, bytes(e, error)); });
        };
        Cheevos::get().setHost(host);
    });
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_setHardcore(JNIEnv*, jclass, jboolean enabled) {
    Cheevos::get().setHardcore(enabled);
}

JNIEXPORT jboolean JNICALL Java_com_swordfish_libretrodroid_Cheevos_isHardcore(JNIEnv*, jclass) {
    return Cheevos::get().isHardcore();
}

JNIEXPORT jbyteArray JNICALL Java_com_swordfish_libretrodroid_Cheevos_userAgentClauseBytes(JNIEnv* env, jclass) {
    return bytes(env, Cheevos::get().userAgentClause());
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_loginWithPasswordBytes(JNIEnv* env, jclass, jbyteArray user, jbyteArray password) {
    std::string secret = text(env, password);
    Cheevos::get().loginWithPassword(text(env, user), secret);
    secret.assign(secret.size(), '\0');
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_loginWithTokenBytes(JNIEnv* env, jclass, jbyteArray user, jbyteArray token) {
    Cheevos::get().loginWithToken(text(env, user), text(env, token));
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_logout(JNIEnv*, jclass) {
    Cheevos::get().logout();
}

JNIEXPORT jbyteArray JNICALL Java_com_swordfish_libretrodroid_Cheevos_userInfoBytes(JNIEnv* env, jclass) {
    return bytes(env, Cheevos::get().userInfo());
}

JNIEXPORT jbyteArray JNICALL Java_com_swordfish_libretrodroid_Cheevos_hashFileBytes(JNIEnv* env, jclass, jint console, jbyteArray path) {
    return bytes(env, Cheevos::hashFile((uint32_t) console, text(env, path)));
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_prepareConsole(JNIEnv*, jclass, jint console) {
    Cheevos::get().prepareConsole((uint32_t) console);
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_loadGameBytes(JNIEnv* env, jclass, jbyteArray hash) {
    Cheevos::get().loadGame(text(env, hash));
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_unloadGame(JNIEnv*, jclass) {
    Cheevos::get().unloadGame();
}

JNIEXPORT jbyteArray JNICALL Java_com_swordfish_libretrodroid_Cheevos_gameSummaryBytes(JNIEnv* env, jclass) {
    return bytes(env, Cheevos::get().gameSummary());
}

JNIEXPORT jbyteArray JNICALL Java_com_swordfish_libretrodroid_Cheevos_achievementListBytes(JNIEnv* env, jclass) {
    return bytes(env, Cheevos::get().achievementList());
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_serverResponseBytes(JNIEnv* env, jclass, jlong id, jint status, jbyteArray body) {
    Cheevos::get().serverResponse((uint64_t) id, status, text(env, body));
}

JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_Cheevos_idle(JNIEnv*, jclass) {
    Cheevos::get().idle();
}

JNIEXPORT jboolean JNICALL Java_com_swordfish_libretrodroid_Cheevos_canPause(JNIEnv*, jclass) {
    return Cheevos::get().canPause();
}

JNIEXPORT jboolean JNICALL Java_com_swordfish_libretrodroid_Cheevos_isActive(JNIEnv*, jclass) {
    return Cheevos::get().isActive();
}

}
