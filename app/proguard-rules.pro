# Pas de minification en 1.0.0. Garder le nom du listener et du service si la minification est activée un jour.
-keep class com.hugo.redmagicisland.service.IslandNotificationsListener { *; }
-keep class com.hugo.redmagicisland.service.IslandService { *; }
-keep class com.hugo.redmagicisland.service.BootReceiver { *; }
