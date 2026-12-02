// Contributors: Claude (Opus 5.5, Anthropic) (drafted the Hilt bindings of the photo preparation
// and
// cache, #424); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Tells Hilt to inject [AndroidPhotoPreparer] and [FilePhotoCache] for the album (#424). */
@Module
@InstallIn(SingletonComponent::class)
interface PhotoPreparationModule {
  @Binds fun photoPreparer(preparer: AndroidPhotoPreparer): PhotoPreparer

  @Binds fun photoCache(cache: FilePhotoCache): PhotoCache
}
