package fr.bajou.app.ui

import fr.bajou.app.R
import fr.bajou.core.triage.Cheeks

/** Written by `layers.py` and `pack.py`, with the pictures `room_*`. Positions are in pixels of the empty room. */

internal val dayRoom = RoomArt(
    R.drawable.room_day, 1080f, 2337f,
    books = listOf(
        Layer(R.drawable.room_day_book_0, 547f, 371f),
        Layer(R.drawable.room_day_book_1, 596f, 377f),
        Layer(R.drawable.room_day_book_2, 619f, 372f),
        Layer(R.drawable.room_day_book_3, 641f, 376f),
        Layer(R.drawable.room_day_book_4, 642f, 366f),
        Layer(R.drawable.room_day_book_5, 681f, 381f),
        Layer(R.drawable.room_day_book_6, 682f, 366f),
        Layer(R.drawable.room_day_book_7, 700f, 390f),
        Layer(R.drawable.room_day_book_8, 715f, 361f),
        Layer(R.drawable.room_day_book_9, 762f, 372f),
        Layer(R.drawable.room_day_book_10, 784f, 392f),
        Layer(R.drawable.room_day_book_11, 801f, 390f),
        Layer(R.drawable.room_day_book_12, 809f, 384f),
        Layer(R.drawable.room_day_book_13, 824f, 377f),
    ),
    boxes = listOf(
        Layer(R.drawable.room_day_box_0, 0f, 1053f),
        Layer(R.drawable.room_day_box_1, 120f, 1029f),
        Layer(R.drawable.room_day_box_2, 852f, 1082f),
        Layer(R.drawable.room_day_box_3, 0f, 991f),
        Layer(R.drawable.room_day_box_4, 124f, 1000f),
        Layer(R.drawable.room_day_box_5, 592f, 920f),
        Layer(R.drawable.room_day_box_6, 0f, 885f),
    ),
    photos = listOf(
        Layer(R.drawable.room_day_photo_0, 86f, 1391f),
        Layer(R.drawable.room_day_photo_1, 117f, 1426f),
        Layer(R.drawable.room_day_photo_2, 749f, 1400f),
        Layer(R.drawable.room_day_photo_3, 645f, 1437f),
        Layer(R.drawable.room_day_photo_4, 3f, 1345f),
        Layer(R.drawable.room_day_photo_5, 814f, 1347f),
        Layer(R.drawable.room_day_photo_6, 232f, 1447f),
    ),
    frames = listOf(
        FrameLayer(Layer(R.drawable.room_day_frame_0, 549f, 586f), floatArrayOf(538.7f, 612.3f, 676.4f, 613.1f, 674.9f, 793.3f, 538.7f, 792.0f)),
        FrameLayer(Layer(R.drawable.room_day_frame_1, 711f, 587f), floatArrayOf(734.3f, 602.9f, 846.2f, 603.5f, 843.5f, 749.5f, 732.6f, 748.5f)),
        FrameLayer(Layer(R.drawable.room_day_frame_2, 862f, 626f), floatArrayOf(890.1f, 653.0f, 988.9f, 653.6f, 985.4f, 781.6f, 887.4f, 780.7f)),
    ),
    bajou = mapOf(
        Cheeks.Full to Layer(R.drawable.room_day_bajou_full, 165f, 794f),
        Cheeks.Half to Layer(R.drawable.room_day_bajou_half, 211f, 814f),
    ),
)

internal val eveningRoom = RoomArt(
    R.drawable.room_evening, 1080f, 2337f,
    books = listOf(
        Layer(R.drawable.room_evening_book_0, 547f, 365f),
        Layer(R.drawable.room_evening_book_1, 594f, 375f),
        Layer(R.drawable.room_evening_book_2, 619f, 366f),
        Layer(R.drawable.room_evening_book_3, 640f, 369f),
        Layer(R.drawable.room_evening_book_4, 643f, 366f),
        Layer(R.drawable.room_evening_book_5, 680f, 375f),
        Layer(R.drawable.room_evening_book_6, 681f, 361f),
        Layer(R.drawable.room_evening_book_7, 700f, 385f),
        Layer(R.drawable.room_evening_book_8, 717f, 361f),
        Layer(R.drawable.room_evening_book_9, 759f, 364f),
        Layer(R.drawable.room_evening_book_10, 763f, 386f),
        Layer(R.drawable.room_evening_book_11, 786f, 381f),
        Layer(R.drawable.room_evening_book_12, 791f, 371f),
        Layer(R.drawable.room_evening_book_13, 810f, 362f),
    ),
    boxes = listOf(
        Layer(R.drawable.room_evening_box_0, 0f, 1137f),
        Layer(R.drawable.room_evening_box_1, 124f, 1032f),
        Layer(R.drawable.room_evening_box_2, 852f, 1117f),
    ),
    photos = listOf(
        Layer(R.drawable.room_evening_photo_0, 90f, 1391f),
        Layer(R.drawable.room_evening_photo_1, 120f, 1426f),
        Layer(R.drawable.room_evening_photo_2, 753f, 1400f),
        Layer(R.drawable.room_evening_photo_3, 654f, 1437f),
        Layer(R.drawable.room_evening_photo_4, 14f, 1345f),
        Layer(R.drawable.room_evening_photo_5, 814f, 1347f),
        Layer(R.drawable.room_evening_photo_6, 251f, 1447f),
    ),
    frames = listOf(
        FrameLayer(Layer(R.drawable.room_evening_frame_0, 549f, 580f), floatArrayOf(538.7f, 612.3f, 676.4f, 613.1f, 674.9f, 793.3f, 538.7f, 792.0f)),
        FrameLayer(Layer(R.drawable.room_evening_frame_1, 705f, 582f), floatArrayOf(734.3f, 602.9f, 846.2f, 603.5f, 843.5f, 749.5f, 732.6f, 748.5f)),
        FrameLayer(Layer(R.drawable.room_evening_frame_2, 854f, 635f), floatArrayOf(890.1f, 653.0f, 988.9f, 653.6f, 985.4f, 781.6f, 887.4f, 780.7f)),
    ),
    bajou = mapOf(
        Cheeks.Light to Layer(R.drawable.room_evening_bajou_light, 544f, 784f),
        Cheeks.Half to Layer(R.drawable.room_evening_bajou_few, 260f, 874f),
    ),
)
