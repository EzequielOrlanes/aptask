package com.aptasks.exception

import java.util.UUID

class FinePhotoNotFoundException(id: UUID) : RuntimeException("A multa $id não tem foto.")
