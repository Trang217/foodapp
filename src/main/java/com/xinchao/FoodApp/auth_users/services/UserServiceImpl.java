package com.xinchao.FoodApp.auth_users.services;

import com.xinchao.FoodApp.auth_users.dtos.ChangePasswordDTO;
import com.xinchao.FoodApp.auth_users.dtos.UserDTO;
import com.xinchao.FoodApp.auth_users.entity.User;
import com.xinchao.FoodApp.auth_users.repository.UserRepository;
import com.xinchao.FoodApp.aws.AWSS3Service;
import com.xinchao.FoodApp.email_notification.dtos.NotificationDTO;
import com.xinchao.FoodApp.email_notification.service.NotificationService;
import com.xinchao.FoodApp.exceptions.BadRequestException;
import com.xinchao.FoodApp.exceptions.NotFoundException;
import com.xinchao.FoodApp.response.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.modelmapper.TypeToken;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.net.URL;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserServiceImpl implements UserService{
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ModelMapper modelMapper;
    private final NotificationService notificationService;
    private final AWSS3Service awss3Service;

    @Override
    public User getCurrentLogInUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new NotFoundException("no user found"));
    }

    @Override
    public Response<List<UserDTO>> getAllUsers() {
        log.info("inside getAllUsers()");
        List<User> users = userRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        List<UserDTO> userDtos = modelMapper.map(users, new TypeToken<List<UserDTO>>(){}.getType());
        return Response.<List<UserDTO>>builder()
                .statusCode(HttpStatus.OK.value())
                .message("all users retrieved ok")
                .data(userDtos)
                .build();
    }

    @Override
    public Response<UserDTO> getOwnAccountDetails() {
        log.info("inside getOwnAccountDetails()");
        User user = getCurrentLogInUser();
        UserDTO userDTO = modelMapper.map(user, UserDTO.class);
        return Response.<UserDTO>builder()
                .statusCode(HttpStatus.OK.value())
                .message("user dto retrieved ok")
                .data(userDTO)
                .build();
    }

    @Override
    public Response<?> updateOwnAccount(UserDTO userDTO) {
        log.info("inside updateOwnAccount()");
        // fetch current login user
        User user = getCurrentLogInUser();
        String profileUrl = user.getProfileUrl();
        MultipartFile imageFile = userDTO.getImageFile();
        // check if new imagefile was provided
        if(imageFile != null && !imageFile.isEmpty()){
            // delete old image in cloud if it exists
            if(profileUrl != null && !profileUrl.isEmpty()){
                String keyName = profileUrl.substring(profileUrl.lastIndexOf("/") + 1);
                awss3Service.deleteFile("profile/" + keyName);
                log.info("delete old profile image from s3");
            }
            // upload new image
            String imageName = UUID.randomUUID().toString() + "_" + imageFile.getOriginalFilename();
            URL newImageUrl = awss3Service.loadFile("profile/" + imageName, imageFile);
            user.setProfileUrl(newImageUrl.toString());
        }

        // update user detail
        if(userDTO.getName() != null) {
            user.setName(userDTO.getName());
        }
        if(userDTO.getAddress() != null) {
            user.setAddress(userDTO.getAddress());
        }
        if(userDTO.getPhoneNumber() != null) {
            user.setPhoneNumber(userDTO.getPhoneNumber());
        }
        if(userDTO.getPassword() != null) {
            user.setPassword(passwordEncoder.encode(userDTO.getPassword()));
        }

        if(userDTO.getEmail() != null && !userDTO.getEmail().equals(user.getEmail())) {
            // check if the new email is already taken
            if(userRepository.existsByEmail(userDTO.getEmail())){
                throw new BadRequestException("Email already exist");
            }
            user.setEmail(userDTO.getEmail());
        }
        // save the user
        userRepository.save(user);

        return Response.builder()
                .statusCode(HttpStatus.OK.value())
                .message("user updated ok")
                .build();
    }

    @Override
    public Response<?> deactivateOwnAccount() {
        log.info("Inside deactivateOwnAccount");

        // deactivate the user
        User user = getCurrentLogInUser();
        user.setActive(false);
        userRepository.save(user);

        // send email after deactivate user
        NotificationDTO notificationDTO =  NotificationDTO.builder()
                .recipient(user.getEmail())
                .subject("Account Deactivate")
                .body("Your Account has been deactivated. If it is a mistake, please contact our customer service.")
                .build();
       notificationService.sendEmail(notificationDTO);

        return Response.builder()
                .statusCode(HttpStatus.OK.value())
                .message("Account deactivate successfully")
                .build();
    }

    @Override
    public Response<?> updateUserImage(MultipartFile imageFile) {
        log.info("inside updateUserImage()");
        if(imageFile == null || imageFile.isEmpty()){
            throw new BadRequestException("image is required");
        }

        if (imageFile.getSize() > 5 * 1024 * 1024) {
            throw new BadRequestException("Maximum image size is 5 MB");
        }
        // fetch current user
        User user = getCurrentLogInUser();
        String profileUrl = user.getProfileUrl();

        // upload new image
        String imageName = UUID.randomUUID().toString() + "_" + imageFile.getOriginalFilename();
        URL newImageUrl = awss3Service.loadFile("profile/" + imageName, imageFile) ;
        user.setProfileUrl(newImageUrl.toString());
        userRepository.save(user);

        // delete old image in cloud if it exists
        if(profileUrl != null && !profileUrl.isEmpty()){
            String keyName = profileUrl.substring(profileUrl.lastIndexOf("/") + 1);
            awss3Service.deleteFile("profile/" + keyName);
            log.info("delete old profile image from s3");
        }

        return Response.builder()
                .statusCode(HttpStatus.OK.value())
                .message("updated user image")
                .build();
    }

    @Override
    public Response<?> changePassword(ChangePasswordDTO changePasswordDTO) {
        log.info("inside changePassword");
        User user = getCurrentLogInUser();
        if(!passwordEncoder.matches(
                changePasswordDTO.getCurrentPassword(),
                user.getPassword()
        )){
            throw new BadRequestException("Your current password is incorrect");
        }

        if(changePasswordDTO.getCurrentPassword().equals(changePasswordDTO.getNewPassword())){
            throw new BadRequestException("New password must be different from current password");
        }

        user.setPassword(passwordEncoder.encode(changePasswordDTO.getNewPassword()));
        userRepository.save(user);

        return Response.builder()
                .statusCode(HttpStatus.OK.value())
                .message("New password has been updated successfully")
                .build();
    }

    @Override
    public Response<?> updateAccountInfo(UserDTO userDTO) {
        log.info("inside updateAccountInfo()");
        // fetch current login user
        User user = getCurrentLogInUser();
        // update user detail
        if(userDTO.getName() != null) {
            user.setName(userDTO.getName());
        }
        if(userDTO.getAddress() != null) {
            user.setAddress(userDTO.getAddress());
        }
        if(userDTO.getPhoneNumber() != null) {
            user.setPhoneNumber(userDTO.getPhoneNumber());
        }

        if(userDTO.getEmail() != null && !userDTO.getEmail().equals(user.getEmail())) {
            // check if the new email is already taken
            if(userRepository.existsByEmail(userDTO.getEmail())){
                throw new BadRequestException("Email already exist");
            }
            user.setEmail(userDTO.getEmail());
        }
        // save the user
        userRepository.save(user);

        return Response.builder()
                .statusCode(HttpStatus.OK.value())
                .message("user updated partly ok")
                .build();
    }
}
