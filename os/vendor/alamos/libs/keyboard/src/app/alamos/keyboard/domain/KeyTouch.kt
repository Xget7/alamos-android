package app.alamos.keyboard.domain

class KeyTouch {
    var pressed: Key? = null
        private set
    var finger: Int? = null
        private set

    fun down(finger: Int, key: Key?) {
        this.finger = finger
        pressed = key
    }

    fun slide(key: Key?) {
        if (finger != null) pressed = key
    }

    fun lift(): Key? = pressed.also { show(null) }

    fun show(key: Key?) {
        pressed = key
        finger = null
    }

    fun cancel() = show(null)
}
