                }
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val latestTag = json.optString("tag_name", "").removePrefix("v").trim()
                    val current = currentVersionName().trim()
                    var apkUrl = ""
                    val assetsArr = json.optJSONArray("assets")
                    if (assetsArr != null) {
                        for (i in 0 until assetsArr.length()) {
                            val asset = assetsArr.optJSONObject(i) ?: continue
                            val name = asset.optString("name", "").lowercase(Locale.US)
                            val dlUrl = asset.optString("browser_download_url", "")
                            if (name.endsWith(".apk") && dlUrl.isNotBlank()) { apkUrl = dlUrl; break }
                        }
                    }
                    runOnUiThread {
                        if (latestTag.isNotEmpty() && isRemoteVersionNewer(current, latestTag)) {
                            val existing = pendingApkFile
                            if (existing != null && existing.exists() && existing.length() > 0L && pendingApkVersion == latestTag) {
                                showReadyUpdateDialog(existing, current, latestTag)
                            } else if (apkUrl.isNotBlank()) {
                                if (canWriteToDownloads()) downloadApkInBackground(apkUrl, current, latestTag, silentIfUpToDate)
                                else {
                                    pendingApkUrl = apkUrl; pendingCurrentVersion = current
                                    pendingLatestTag = latestTag; pendingSilent = silentIfUpToDate
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) requestManageStoragePermission()
                                    else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        ActivityCompat.requestPermissions(
                                            this@MainActivity,
                                            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE),
                                            REQ_STORAGE
                                        )
                                    } else downloadApkInBackground(apkUrl, current, latestTag, silentIfUpToDate)
                                }
                            } else if (!silentIfUpToDate) {
                                Toast.makeText(this, normalizeDigits("v$current -> v$latestTag"), Toast.LENGTH_LONG).show()
                            }
                        } else if (!silentIfUpToDate) {
                            Toast.makeText(this, normalizeDigits("v$current"), Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (_: Exception) {
                if (!silentIfUpToDate) runOnUiThread { Toast.makeText(this, getString(R.string.status_offline), Toast.LENGTH_SHORT).show() }
            }
        }
