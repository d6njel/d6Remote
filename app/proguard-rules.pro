# Die App selbst nutzt keine Reflexion. QR-Scanner (ML Kit, Play-Dienste), Compose und Coroutines bringen ihre
# Keep-Regeln in den Bibliotheken mit.
# Der Verlauf speichert die Namen von Status und liest sie mit valueOf wieder ein.
-keepclassmembers enum de.d6downloader.remote.data.Status { *; }
