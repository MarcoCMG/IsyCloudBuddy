package fr.sos82.isycloudbuddy.provider

import fr.sos82.isycloudbuddy.domain.TITAN_LOCAL_REGISTERS
import fr.sos82.isycloudbuddy.domain.TitanCadence
import fr.sos82.isycloudbuddy.domain.TitanLocalConfig
import fr.sos82.isycloudbuddy.domain.TitanLocalData
import fr.sos82.isycloudbuddy.domain.parseTitanLocal
import fr.sos82.isycloudbuddy.provider.opendtu.LocalHttpClient

/**
 * Lecture locale des Titan (v0.3.7), protocole de l'intégration
 * de Khirale (MIT) : POST /rpc/Indevolt.GetData?config={"t":[…]}
 * sur le port 8080, adresse locale validée par LocalHttpClient
 * (aucune adresse Internet en clair). Lecture seule :
 * aucune écriture locale n'est envoyée aux Titan.
 */
object TitanLocalSync {

    suspend fun fetchOne(config: TitanLocalConfig): TitanLocalData =
        try {
            val registers = TITAN_LOCAL_REGISTERS.joinToString(",")
            val body = LocalHttpClient.post(
                host = config.host,
                port = config.port,
                // Même forme que le repo de référence, sans espaces.
                path = "/rpc/Indevolt.GetData?config=" +
                    "{\"t\":[$registers]}",
                deviceLabel = "Titan « ${config.label} »",
            )
            val data = parseTitanLocal(
                config.deviceId, config.label, body,
                System.currentTimeMillis(),
                backupMicroOptIn = config.backupMicroEnabled,
            )
            if (data.socPercent == null && data.pvStrings.isEmpty() &&
                data.batteryPowerW == null
            ) {
                throw ProviderException.Service(
                    "Réponse Titan illisible : vérifiez l'adresse " +
                        "et que le mode local (API HTTP) est actif " +
                        "sur la batterie.",
                )
            }
            data
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            TitanLocalData(
                deviceId = config.deviceId,
                label = config.label,
                fetchedAtMs = System.currentTimeMillis(),
                error = (e as? ProviderException)?.message
                    ?: e.message ?: "Lecture Titan locale impossible.",
                transportUsed =
                    "Cloud Isypower (repli, local injoignable)",
            )
        }

    suspend fun fetchAll(
        configs: List<TitanLocalConfig>,
    ): List<TitanLocalData> = configs.map { fetchOne(it) }
}
