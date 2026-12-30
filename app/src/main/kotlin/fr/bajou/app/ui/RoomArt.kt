package fr.bajou.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import fr.bajou.app.R
import fr.bajou.core.triage.Cheeks

/** Written by `layersW.py` and `packW.py`, with the pictures `room_*`. Positions are in pixels of the empty room. */

internal val dayRoom = RoomArt(
    R.drawable.room_day, 1360f, 3050f, top = 448f, bottom = 1716f,
    outside = Outside(Layer(R.drawable.room_day_sky, 172f, 552f), Layer(R.drawable.room_day_hills, 172f, 858f), listOf(R.drawable.room_day_cloud_0, R.drawable.room_day_cloud_1), Rect(242.9f, 621.6f, 592.7f, 1053.5f)),
    curtains = listOf(Rect(134.5f, 573.3f, 256.2f, 1163.9f), Rect(582.5f, 573.6f, 688.8f, 1169.7f)),
    books = listOf(
        Layer(R.drawable.room_day_book_0, 684f, 586f),
        Layer(R.drawable.room_day_book_1, 733f, 596f),
        Layer(R.drawable.room_day_book_2, 751f, 580f),
        Layer(R.drawable.room_day_book_3, 775f, 594f),
        Layer(R.drawable.room_day_book_4, 772f, 587f),
        Layer(R.drawable.room_day_book_5, 811f, 599f),
        Layer(R.drawable.room_day_book_6, 811f, 585f),
        Layer(R.drawable.room_day_book_7, 828f, 605f),
        Layer(R.drawable.room_day_book_8, 843f, 581f),
        Layer(R.drawable.room_day_book_9, 885f, 591f),
        Layer(R.drawable.room_day_book_10, 905f, 609f),
        Layer(R.drawable.room_day_book_11, 921f, 608f),
        Layer(R.drawable.room_day_book_12, 930f, 603f),
        Layer(R.drawable.room_day_book_13, 943f, 596f),
    ),
    boxes = listOf(
        Layer(R.drawable.room_day_box_0, 2f, 1179f),
        Layer(R.drawable.room_day_box_1, 212f, 1165f),
        Layer(R.drawable.room_day_box_2, 937f, 1220f),
        Layer(R.drawable.room_day_box_3, 2f, 1060f),
        Layer(R.drawable.room_day_box_4, 252f, 1079f),
        Layer(R.drawable.room_day_box_5, 727f, 1098f),
        Layer(R.drawable.room_day_box_6, 3f, 969f),
    ),
    photos = listOf(
        Layer(R.drawable.room_day_photo_0, 259f, 1533f),
        Layer(R.drawable.room_day_photo_1, 290f, 1566f),
        Layer(R.drawable.room_day_photo_2, 873f, 1542f),
        Layer(R.drawable.room_day_photo_3, 777f, 1576f),
        Layer(R.drawable.room_day_photo_4, 167f, 1491f),
        Layer(R.drawable.room_day_photo_5, 934f, 1491f),
        Layer(R.drawable.room_day_photo_6, 375f, 1585f),
    ),
    frames = listOf(
        FrameLayer(Layer(R.drawable.room_day_frame_0, 688f, 788f), floatArrayOf(678.8f, 813.6f, 806.1f, 814.3f, 804.7f, 980.9f, 678.8f, 979.7f)),
        FrameLayer(Layer(R.drawable.room_day_frame_1, 841f, 790f), floatArrayOf(859.6f, 804.8f, 963.1f, 805.4f, 960.6f, 940.4f, 858f, 939.5f)),
        FrameLayer(Layer(R.drawable.room_day_frame_2, 979f, 827f), floatArrayOf(1003.7f, 851.1f, 1095.1f, 851.7f, 1091.8f, 970.1f, 1001.2f, 969.2f)),
    ),
    bajou = mapOf(
        Cheeks.Full to BajouArt(
            R.drawable.room_day_bajou_full_rest, R.drawable.room_day_bajou_full_blink, R.drawable.room_day_bajou_full_joy, 299f, 949f, 0.07f,
            Relief(16, 18, "BBBBBBCCCCBBBBBBBBBBBBBCCCCBBBBBBBBBBBBBCCCCBBBBBBBBBBBBBCCCCBBBBBBBBBBBBBCCCCBBBBBBBBBBBBBDEEEDBBBBCCDDDDDDEEEEECDDCCCDDDDDDEFFEEDDCCCCDDDDEEEFFFEEECCCCCCCCEEDEEEDEEDCCCCCDDDDCDDDCDCCCCCDDDDDEDGGGGDDDCCCAAAAAAFGGGGFEDDDCAAAAAAFGGGFEDDDDCCCCCCCCDECCCCCCCCCCCCCCCDDCCCCCCCCCCCCCCCDDCCCCCCCCCCCCCCCDDCCCCCCCCCCCCCCCDDCCCCCCCC"),
            ears = listOf(Offset(266.6f, 164f), Offset(492.4f, 163f)),
        ),
        Cheeks.Half to BajouArt(
            R.drawable.room_day_bajou_half_rest, R.drawable.room_day_bajou_half_blink, R.drawable.room_day_bajou_half_joy, 344f, 966f, 0.05f,
            Relief(16, 18, "BBBBBBBCCCBBBBBBBBBBBBBBCCCBBBBBBBBBBBBBBCCCBBBBBBBBBBBBBBCCCBBBBBBBBBBBBBBCCCBBBBBBBCCCCCCDDEDDBBBBBBCCCCDDEEEEEDCCCCCCCCCCDEEEEEDCCCCCDDDDDDEEEEEDDDDDDDDDDDDDEEEDDDDDDDDDDDDDCGGGCDDDDDDEEEEEEEGGGEEEEEEEBBBBBBGGGGGFEEEEEBBBBBBFGGGFEEDDDDDDDDDDDCDCDDDDDDDDDDDDDDCDCDDDDDDDDDDDDDDCDCDDDDDDDDDDDDDDCCCDDDDDDDDDDDDDDCCCDDDDDDD"),
            ears = listOf(Offset(225.8f, 162f), Offset(443.3f, 161f)),
        ),
    ),
)

internal val eveningRoom = RoomArt(
    R.drawable.room_evening, 1360f, 3050f, top = 448f, bottom = 1716f,
    outside = Outside(Layer(R.drawable.room_evening_sky, 172f, 552f), Layer(R.drawable.room_evening_hills, 172f, 858f), listOf(R.drawable.room_evening_cloud_0, R.drawable.room_evening_cloud_1), Rect(242.9f, 621.6f, 592.7f, 1053.5f)),
    curtains = listOf(Rect(134.5f, 573.3f, 256.2f, 1163.9f), Rect(582.5f, 573.6f, 688.8f, 1169.7f)),
    lights = Lights(bulbs = floatArrayOf(-18.6f, 463.3f, 47.8f, 492.4f, 113.8f, 510.3f, 179.2f, 510.3f, 244.4f, 492.1f, 309.5f, 462.7f, 376.3f, 492f, 442.9f, 510.1f, 509.3f, 510f, 575.7f, 491.8f, 642.5f, 462.1f, 709.6f, 491.6f, 776.8f, 509.8f, 844.1f, 509.8f, 912f, 491.4f, 980.4f, 461.5f, 1047.8f, 491.2f, 1115.6f, 509.6f, 1183.9f, 509.5f, 1253.2f, 491f, 1323.2f, 460.9f), lamp = Offset(1177.7f, 803.3f), mug = Offset(870.6f, 1195.5f)),
    books = listOf(
        Layer(R.drawable.room_evening_book_0, 678f, 582f),
        Layer(R.drawable.room_evening_book_1, 733f, 595f),
        Layer(R.drawable.room_evening_book_2, 753f, 581f),
        Layer(R.drawable.room_evening_book_3, 759f, 585f),
        Layer(R.drawable.room_evening_book_4, 786f, 587f),
        Layer(R.drawable.room_evening_book_5, 810f, 594f),
        Layer(R.drawable.room_evening_book_6, 812f, 579f),
        Layer(R.drawable.room_evening_book_7, 842f, 600f),
        Layer(R.drawable.room_evening_book_8, 844f, 581f),
        Layer(R.drawable.room_evening_book_9, 885f, 580f),
        Layer(R.drawable.room_evening_book_10, 902f, 601f),
        Layer(R.drawable.room_evening_book_11, 915f, 605f),
        Layer(R.drawable.room_evening_book_12, 909f, 599f),
        Layer(R.drawable.room_evening_book_13, 943f, 591f),
    ),
    boxes = listOf(
        Layer(R.drawable.room_evening_box_0, 2f, 1180f),
        Layer(R.drawable.room_evening_box_1, 215f, 1166f),
        Layer(R.drawable.room_evening_box_2, 939f, 1222f),
    ),
    photos = listOf(
        Layer(R.drawable.room_evening_photo_0, 264f, 1533f),
        Layer(R.drawable.room_evening_photo_1, 291f, 1566f),
        Layer(R.drawable.room_evening_photo_2, 877f, 1542f),
        Layer(R.drawable.room_evening_photo_3, 786f, 1576f),
        Layer(R.drawable.room_evening_photo_4, 194f, 1491f),
        Layer(R.drawable.room_evening_photo_5, 934f, 1491f),
        Layer(R.drawable.room_evening_photo_6, 418f, 1585f),
    ),
    frames = listOf(
        FrameLayer(Layer(R.drawable.room_evening_frame_0, 688f, 783f), floatArrayOf(678.8f, 813.6f, 806.1f, 814.3f, 804.7f, 980.9f, 678.8f, 979.7f)),
        FrameLayer(Layer(R.drawable.room_evening_frame_1, 845f, 786f), floatArrayOf(859.6f, 804.8f, 963.1f, 805.4f, 960.6f, 940.4f, 858f, 939.5f)),
        FrameLayer(Layer(R.drawable.room_evening_frame_2, 974f, 835f), floatArrayOf(1003.7f, 851.1f, 1095.1f, 851.7f, 1091.8f, 970.1f, 1001.2f, 969.2f)),
    ),
    bajou = mapOf(
        Cheeks.Light to BajouArt(
            R.drawable.room_evening_bajou_light_rest, R.drawable.room_evening_bajou_light_blink, R.drawable.room_evening_bajou_light_joy, 689f, 973f, -0.40f,
            Relief(16, 18, "<<<<<<<<<========<<<<<<<<=========<<<<<<<==========<<<<<==>>>>>=====<<<<<==>>>>>=====<<<<<==>>>>>=====<<<<<==>>>>>=====<<<<<==>>>>>=====<<<<<==>>>>=============>>>>>==========>>????><<<<<>>>>>>>????><<<<<<<<<<<<=>==<<<<<<<<<<<<<<>==<<<<<<<<<<<<<<===<<<<<<<<<<<<<<===<<<<<<<<<<<<<<===<<<<<<<<<<<<<<<==<<<<<<<<<<<<<<<==<<<<<<"),
            ears = listOf(Offset(138.5f, 33f), Offset(285.4f, 39.4f)), smiling = true,
        ),
        Cheeks.Half to BajouArt(
            R.drawable.room_evening_bajou_few_rest, R.drawable.room_evening_bajou_few_blink, R.drawable.room_evening_bajou_few_joy, 393f, 1058f, 0.08f,
            Relief(16, 18, "CCCCCCCCDCCCCCCCCCCCCCCCCDCCCCCCCCCCCCCCCCDCCCCCCCCCCCCCCCCDCCCCCCCCCCCCCCEEEEECCCCCCDDDDDEFFFFFEDDDDDDDDDDEFFFFFEDDDDDEEEEEEFFFFFEEEEEEDDDDDEEFFFEEEEEEEDDDDEEEEFEEEEEEEEFFFFFFFGGGFFFFFFFFFFFFFFGGGFFFFFFFBBBBBBHGGGHBBBBBBBBBBBBGGGGGBBBBBBEEEEEEEDEDEEEEEEEEEEEEEEDEDEEEEEEEEEEEEEEDEDEEEEEEEEEEEEEEDDDEEEEEEEEEEEEEEDDDEEEEEEE"),
            ears = listOf(Offset(203.4f, 108.7f), Offset(407.6f, 109.2f)),
        ),
    ),
)
