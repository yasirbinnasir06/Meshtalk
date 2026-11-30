package com.meshtalk.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meshtalk.domain.model.Contact
import com.meshtalk.domain.model.ThemeMode
import com.meshtalk.domain.model.UserProfile
import com.meshtalk.domain.repository.ContactRepository
import com.meshtalk.domain.repository.ProfileRepository
import com.meshtalk.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Single on-device preferences store. No network, no cloud, excluded from backup in the manifest. */
val Context.meshTalkDataStore: DataStore<Preferences> by preferencesDataStore(name = "meshtalk")

private object Keys {
    val USER_ID = stringPreferencesKey("user_id")
    val USERNAME = stringPreferencesKey("username")
    val PUBLIC_KEY = stringPreferencesKey("public_key")
    val PRIVATE_KEY_SEALED = stringPreferencesKey("private_key_sealed")
    val RELAY_ENABLED = booleanPreferencesKey("relay_enabled")
    val MESSAGING_ENABLED = booleanPreferencesKey("messaging_enabled")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val CONTACTS = stringSetPreferencesKey("contacts")
}

class DataStoreProfileRepository(private val store: DataStore<Preferences>) : ProfileRepository {
    override val profile: Flow<UserProfile?> = store.data.map { prefs ->
        val id = prefs[Keys.USER_ID]
        val name = prefs[Keys.USERNAME]
        val publicKey = prefs[Keys.PUBLIC_KEY]
        val privateKey = prefs[Keys.PRIVATE_KEY_SEALED]?.let { KeystoreBox.open(it) }
        if (id != null && name != null && publicKey != null && privateKey != null) {
            UserProfile(id, name, publicKey, privateKey)
        } else {
            null
        }
    }

    override suspend fun save(profile: UserProfile) {
        val sealed = KeystoreBox.seal(profile.privateKey)
        store.edit {
            it[Keys.USER_ID] = profile.id
            it[Keys.USERNAME] = profile.username
            it[Keys.PUBLIC_KEY] = profile.publicKey
            it[Keys.PRIVATE_KEY_SEALED] = sealed
        }
    }

    override suspend fun deleteAllLocalData() {
        store.edit { it.clear() }
    }
}

class DataStoreSettingsRepository(private val store: DataStore<Preferences>) : SettingsRepository {
    /** Relay Mode is OFF unless the user has explicitly enabled it. */
    override val relayEnabled: Flow<Boolean> = store.data.map { it[Keys.RELAY_ENABLED] ?: false }
    override val messagingEnabled: Flow<Boolean> = store.data.map { it[Keys.MESSAGING_ENABLED] ?: true }

    override val themeMode: Flow<ThemeMode> = store.data.map { prefs ->
        ThemeMode.entries.firstOrNull { it.name == prefs[Keys.THEME_MODE] } ?: ThemeMode.SYSTEM
    }

    override suspend fun setRelayEnabled(enabled: Boolean) {
        store.edit { it[Keys.RELAY_ENABLED] = enabled }
    }

    override suspend fun setMessagingEnabled(enabled: Boolean) {
        store.edit { it[Keys.MESSAGING_ENABLED] = enabled }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[Keys.THEME_MODE] = mode.name }
    }
}

/** Contacts are stored as "id|publicKey|displayName"; neither id, key (Base64url) nor the rest may break the first two '|'. */
class DataStoreContactRepository(private val store: DataStore<Preferences>) : ContactRepository {
    override val contacts: Flow<List<Contact>> = store.data.map { prefs ->
        prefs[Keys.CONTACTS].orEmpty()
            .mapNotNull { entry ->
                val parts = entry.split("|", limit = 3)
                if (parts.size == 3) Contact(id = parts[0], displayName = parts[2], publicKey = parts[1]) else null
            }
            .sortedBy { it.displayName.lowercase() }
    }

    override fun observe(id: String): Flow<Contact?> = contacts.map { list -> list.firstOrNull { it.id == id } }

    override suspend fun add(contact: Contact) {
        store.edit { prefs ->
            val current = prefs[Keys.CONTACTS].orEmpty().filterNot { it.startsWith(contact.id + "|") }.toSet()
            prefs[Keys.CONTACTS] = current + "${contact.id}|${contact.publicKey}|${contact.displayName}"
        }
    }
}
