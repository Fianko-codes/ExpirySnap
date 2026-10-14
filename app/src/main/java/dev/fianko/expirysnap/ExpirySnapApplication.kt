package dev.fianko.expirysnap

import android.app.Application

class ExpirySnapApplication : Application() {
  val container: AppContainer by lazy { AppContainer(this) }
}
