package com.example.schedulelink.data

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Firestoreのクエリ結果をリアルタイムに流すFlow。家族間の同時編集を反映するために使う。 */
fun Query.observeAsFlow(): Flow<QuerySnapshot> = callbackFlow {
    val registration = addSnapshotListener { snapshot, error ->
        if (error != null) {
            close(error)
            return@addSnapshotListener
        }
        if (snapshot != null) trySend(snapshot)
    }
    awaitClose { registration.remove() }
}

fun DocumentReference.observeAsFlow(): Flow<DocumentSnapshot> = callbackFlow {
    val registration = addSnapshotListener { snapshot, error ->
        if (error != null) {
            close(error)
            return@addSnapshotListener
        }
        if (snapshot != null) trySend(snapshot)
    }
    awaitClose { registration.remove() }
}

/**
 * 家族のデータ(予定・目的・中日程)の購読用。家族グループを抜けた直後やサインアウト直後は、
 * 開いたままの画面の購読が権限切れ(PERMISSION_DENIED)で終わる。その例外をそのまま流すと
 * 画面側(stateIn等)で捕まらずアプリが落ちるため、この場合だけは静かに購読を終える
 * (画面はすぐに家族選択・サインイン画面へ切り替わる)。それ以外のエラーは従来どおり流す。
 */
fun <T> Flow<T>.endOnPermissionDenied(): Flow<T> = catch { e ->
    if (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) return@catch
    throw e
}

// ウィジェットや通知が使う単発の取得。サーバーに届かないときは、端末に保存してある内容を返す。
// get()をそのまま使うと、圏外では返事を待つうちに呼び出し側の制限時間で打ち切られ、表示が空になる。

private const val SERVER_WAIT_MILLIS = 2_500L
/** 直前にサーバーへ届かなかったら、この間は続く取得を待たせず端末の内容を使う。 */
private const val OFFLINE_REMEMBER_MILLIS = 15_000L

@Volatile
private var offlineUntil = 0L

/** 通信が戻ったと分かったときに呼ぶ(次の取得はサーバーに取りに行く)。 */
fun forgetOffline() {
    offlineUntil = 0L
}

private suspend fun <T : Any> preferServer(server: suspend () -> T, cache: suspend () -> T): T {
    if (System.currentTimeMillis() >= offlineUntil) {
        try {
            withTimeoutOrNull(SERVER_WAIT_MILLIS) { server() }?.let { return it }
        } catch (e: FirebaseFirestoreException) {
            if (e.code != FirebaseFirestoreException.Code.UNAVAILABLE) throw e
        }
        offlineUntil = System.currentTimeMillis() + OFFLINE_REMEMBER_MILLIS
    }
    return cache()
}

suspend fun Query.getPreferServer(): QuerySnapshot =
    preferServer({ get(Source.SERVER).await() }, { get(Source.CACHE).await() })

suspend fun DocumentReference.getPreferServer(): DocumentSnapshot =
    preferServer({ get(Source.SERVER).await() }, { get(Source.CACHE).await() })
