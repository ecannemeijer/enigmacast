# EnigmaCast Privacy Policy

**Effective date:** 2 January 2027

EnigmaCast is a TV app for watching television and other media. Your settings and viewing data are stored on your device unless you choose to sync them.

## Optional Google Drive sync

Google Drive sync is optional. If you enable it, EnigmaCast requests only the `https://www.googleapis.com/auth/drive.file` permission (`drive.file`). This gives the app access only to the files it created itself. The app stores your synced data as one encrypted file in an "EnigmaCast" folder that it creates in your Google Drive. The app cannot see or access any of your other Google Drive files.

The synced data includes your profiles, favourites, watch progress and history, settings, and playlists and providers (including the login details needed to use them). Before anything is uploaded, the data is encrypted on your device with end-to-end AES-256-GCM encryption using your own sync key. Your sync key is not uploaded to Google Drive. Keep this key safe: you need it to read your synced data on another device.

The app communicates directly with Google. The developer never receives or stores your synced data or your sync key, and no servers of the developer are involved in Google Drive sync.

Google sign-in tokens (OAuth tokens) are stored only on your device, encrypted with a key protected by Android Keystore. They are used only to provide the sync feature.

## Optional sync with your own Enigma2 receiver

You can also choose to sync with your own Enigma2 receiver. This sync takes place directly between your device and your receiver on your local network (or through your own VPN). The developer does not receive this data.

## Optional EnigmaCast account

If you choose to create or sign in to an EnigmaCast account, the account server (api.velixatv.com) receives your email address and password to register you or check your login, together with a device identifier, your device name and model, and the app version. This information is used to manage your account, subscription plan, and registered devices. Google Drive sync does not send your synced data or Google tokens to this server.

## No ads and no selling of data

EnigmaCast shows no ads. We do not sell your data, and we do not share your Google user data with anyone.

## Revoking access and deleting your data

- **Revoke access:** Use **Disconnect** in the Google Drive sync settings of EnigmaCast. This removes the Google tokens from your device and requests that Google revoke access. You can also remove access at any time at [Google Account permissions](https://myaccount.google.com/permissions).
- **Delete synced data from Google Drive:** Disconnect Google Drive in EnigmaCast first. Then open [Google Drive](https://drive.google.com/) on the web and delete the **EnigmaCast** folder in **My Drive**. Empty the trash to delete it permanently.
- **Delete local data:** Clear EnigmaCast's storage in your TV's Android settings or uninstall the app.
- **Optional account:** To request deletion of an EnigmaCast account, open a GitHub issue using the link below. Issues are public, so do not post personal information there.

## Google API Services User Data Policy

EnigmaCast's use and transfer of information received from Google APIs to any other app will adhere to the [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), including the Limited Use requirements.

## Contact

For questions about this policy, visit [EnigmaCast issues on GitHub](https://github.com/ecannemeijer/enigmacast/issues).

---

## Nederlands (samenvatting)

**Ingangsdatum:** 2 januari 2027

EnigmaCast is een tv-app. Synchroniseren met Google Drive is optioneel. De app gebruikt alleen de toestemming `drive.file` en heeft uitsluitend toegang tot bestanden die de app zelf heeft gemaakt. De app slaat je gegevens op als één versleuteld bestand in een map "EnigmaCast" in je eigen Google Drive en kan je andere Drive-bestanden niet zien. Je profielen, favorieten, kijkvoortgang, instellingen, afspeellijsten en providers worden vóór het uploaden op je apparaat end-to-end versleuteld met AES-256-GCM en je eigen synchronisatiesleutel. De ontwikkelaar ontvangt of bewaart deze gesynchroniseerde gegevens niet; er zijn geen servers van de ontwikkelaar bij deze synchronisatie betrokken.

Optionele synchronisatie met je eigen Enigma2-ontvanger verloopt via je lokale netwerk (of je eigen VPN). Google-inlogtokens worden alleen versleuteld op je apparaat opgeslagen. Als je een optioneel EnigmaCast-account aanmaakt, ontvangt de accountserver (api.velixatv.com) je e-mailadres en wachtwoord, samen met gegevens over je apparaat en de appversie, om je account en abonnement te beheren.

Je kunt de toegang intrekken met **Ontkoppelen** in de app en via [Google-accountmachtigingen](https://myaccount.google.com/permissions). Verwijder de opgeslagen gegevens daarna in Google Drive door de map **EnigmaCast** in **Mijn Drive** te verwijderen. EnigmaCast toont geen advertenties en verkoopt geen gegevens. Vragen kun je stellen via [EnigmaCast issues op GitHub](https://github.com/ecannemeijer/enigmacast/issues).
